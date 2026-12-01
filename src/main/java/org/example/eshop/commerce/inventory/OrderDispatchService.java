package org.example.eshop.commerce.inventory;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.inventory.InventoryResponses.DispatchPreview;
import org.example.eshop.commerce.inventory.InventoryResponses.DispatchResult;
import org.example.eshop.commerce.inventory.InventoryResponses.QueuePage;
import org.example.eshop.commerce.inventory.OrderDispatchRepository.Balance;
import org.example.eshop.commerce.inventory.OrderDispatchRepository.Hold;
import org.example.eshop.commerce.inventory.OrderDispatchRepository.OrderRow;
import org.example.eshop.commerce.inventory.OrderDispatchRepository.PriorShipment;
import org.example.eshop.commerce.port.CurrentActorPort;
import org.example.eshop.commerce.order.OrderLifecycleService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@Transactional(readOnly = true)
public class OrderDispatchService {
    private final OrderDispatchRepository repository;
    private final CurrentActorPort actors;
    private final Clock clock;
    private final OrderLifecycleService lifecycle;

    public OrderDispatchService(OrderDispatchRepository repository, CurrentActorPort actors, Clock clock,OrderLifecycleService lifecycle) {
        this.repository = repository;
        this.actors = actors;
        this.clock = clock;
        this.lifecycle=lifecycle;
    }

    public QueuePage queue(int page, int size) {
        requireStaff();
        if (page < 0 || size < 1 || size > 100) throw CommerceException.badRequest("INVALID_PAGE", "Trang không hợp lệ.");
        long total = repository.countQueue();
        var items = repository.findQueue(size, (long) page * size);
        return new QueuePage(items, page, size, total, (int) Math.min(Integer.MAX_VALUE, (total + size - 1) / size));
    }

    public DispatchPreview preview(long orderId) {
        requireStaff();
        if (orderId <= 0) throw CommerceException.badRequest("INVALID_ORDER", "Mã đơn không hợp lệ.");
        OrderRow order = findOrder(orderId, false);
        return new DispatchPreview(order.id(), order.number(), order.status(), repository.findHolds(orderId));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DispatchResult dispatch(long orderId, OrderDispatchRequest request, String rawKey) {
        long actor = requireStaff();
        validate(orderId, request, rawKey);
        String key = "dispatch:" + actor + ":" + rawKey;
        // The owner row precedes the order root, matching checkout and cancellation.
        OrderRow snapshot = findOrder(orderId, false);
        if (snapshot.owner() == null) throw CommerceException.conflict("ORDER_UNAVAILABLE", "Đơn không có tài khoản sở hữu.");
        for (long userId : List.of(actor, snapshot.owner()).stream().distinct().sorted().toList()) {
            repository.lockUser(userId);
        }
        OrderRow order = findOrder(orderId, true);
        if (!snapshot.owner().equals(order.owner())) throw CommerceException.conflict("ORDER_CHANGED", "Chủ đơn vừa thay đổi.");
        PriorShipment previous = repository.findShipmentByKey(key).orElse(null);
        if (previous != null) {
            if (previous.orderId() != orderId || previous.warehouseId() != request.warehouseId()
                    || !previous.carrier().equals(request.carrier().trim())
                    || !previous.tracking().equals(request.trackingNumber().trim())
                    || !previous.note().equals(cleanNote(request.note()))) {
                throw CommerceException.conflict("IDEMPOTENCY_CONFLICT", "Mã yêu cầu đã dùng cho phiếu giao khác.");
            }
            return result(previous.id(), true);
        }
        if (!Set.of("PENDING_CONFIRMATION", "CONFIRMED", "PROCESSING").contains(order.status())) {
            throw CommerceException.conflict("ORDER_NOT_DISPATCHABLE", "Đơn không ở trạng thái có thể xuất kho.");
        }
        if (order.couponId() != null) repository.lockCoupon(order.couponId());
        repository.lockPayments(orderId);
        // Historical failures remain evidence, not unpaid obligations. Dispatch needs
        // collected money or a live COD receivable covering the remaining original total.
        var paymentCheckedAt=LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);
        BigDecimal covered=repository.coveredAmount(orderId,paymentCheckedAt);
        BigDecimal total=repository.grandTotal(orderId);
        if (covered.compareTo(total)<0) {
            throw CommerceException.conflict("PAYMENT_UNVERIFIED", "Chưa xác minh thanh toán để xuất kho.");
        }
        var warehouses = repository.lockWarehousesShared();
        if (warehouses.stream().noneMatch(entry -> entry.getKey().equals(request.warehouseId()) && entry.getValue())) {
            throw CommerceException.conflict("WAREHOUSE_INACTIVE", "Kho không tồn tại hoặc đã ngừng hoạt động.");
        }
        // Reservation children are current-read after locking the order; cancellation uses the same order lock.
        var holds = repository.lockHolds(orderId).stream()
                .filter(hold -> hold.warehouseId() == request.warehouseId() && hold.remaining() > 0).toList();
        if (holds.isEmpty()) throw CommerceException.conflict("NO_HELD_STOCK", "Kho này không còn hàng đã giữ cho đơn.");
        var balances = new LinkedHashMap<Long, Balance>();
        var quantities = new LinkedHashMap<Long, Long>();
        for (Hold hold : holds) {
            if (!balances.containsKey(hold.variantId())) {
                Balance balance = repository.lockBalance(hold.warehouseId(), hold.variantId())
                        .orElseThrow(OrderDispatchService::stockConflict);
                balances.put(hold.variantId(), balance);
            }
            quantities.merge(hold.variantId(), (long) hold.remaining(), Long::sum);
        }
        for (var entry : quantities.entrySet()) {
            Balance balance = balances.get(entry.getKey());
            if (balance.onHand() < entry.getValue() || balance.reserved() < entry.getValue()) throw stockConflict();
        }
        // Preserve dispatch from pending orders while recording the same valid,
        // audited forward edges used by the order administration screen.
        if ("PENDING_CONFIRMATION".equals(order.status())) {
            lifecycle.transition(orderId,"PENDING_CONFIRMATION","CONFIRMED","Xác nhận đơn trước khi xuất kho");
        }
        if (!"PROCESSING".equals(order.status())) {
            lifecycle.transition(orderId,"CONFIRMED","PROCESSING","Chuẩn bị xuất kho giao hàng");
        }
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        // The selected service is persisted even when free; unrelated warehouse lines need no job.
        boolean installationRequired = order.assemblyRequested() && holds.stream().anyMatch(Hold::assemblyRequired);
        long shipmentId = insertShipment(orderId, request, key, now, installationRequired);
        for (var entry : quantities.entrySet()) {
            if (repository.shipFromBalance(balances.get(entry.getKey()), entry.getValue().intValue()) != 1) throw stockConflict();
        }
        for (Hold hold : holds) {
            int quantity = hold.remaining();
            if (repository.fulfilHold(hold.id(), quantity) != 1) throw stockConflict();
            repository.insertShipmentItem(shipmentId, orderId, hold.itemId(), quantity);
            repository.insertShipmentMovement(hold, quantity, shipmentId, "Xuất kho đơn " + order.number(), actor, now);
        }
        return result(shipmentId, false);
    }

    private long insertShipment(long orderId, OrderDispatchRequest request, String key, LocalDateTime now, boolean installationRequired) {
        if (repository.trackingInUse(request.carrier().trim(), request.trackingNumber().trim())) {
            throw CommerceException.conflict("TRACKING_IN_USE", "Mã vận đơn đã được sử dụng.");
        }
        try {
            return repository.insertShipment(orderId, request, key, now, installationRequired);
        } catch (DataIntegrityViolationException duplicate) {
            throw CommerceException.conflict("TRACKING_IN_USE", "Mã vận đơn hoặc mã yêu cầu đã được sử dụng.");
        }
    }

    private DispatchResult result(long shipmentId, boolean replayed) {
        var shipment = repository.findShipment(shipmentId)
                .orElseThrow(() -> CommerceException.notFound("Không tìm thấy phiếu giao."));
        var items = repository.findShipmentItems(shipmentId);
        return new DispatchResult(shipment.id(), shipment.orderId(), shipment.warehouseId(),
                shipment.status(), shipment.carrier(), shipment.trackingNumber(), items, replayed);
    }

    private OrderRow findOrder(long id, boolean lock) {
        return repository.findOrder(id, lock).orElseThrow(() -> CommerceException.notFound("Không tìm thấy đơn hàng."));
    }

    private long requireStaff() {
        var actor = actors.currentActor();
        if (actor.userId() == null || Set.of("ADMIN", "STAFF").stream().noneMatch(actor.roles()::contains)) {
            throw CommerceException.forbidden("Chỉ nhân viên hoặc quản trị viên được xuất kho.");
        }
        return actor.userId();
    }

    private static void validate(long orderId, OrderDispatchRequest request, String key) {
        if (orderId <= 0 || request == null || request.warehouseId() == null || request.warehouseId() <= 0
                || request.carrier() == null || request.carrier().isBlank() || request.carrier().trim().length() > 100
                || request.trackingNumber() == null || request.trackingNumber().isBlank()
                || request.trackingNumber().trim().length() > 150
                || request.note() != null && request.note().length() > 1000) {
            throw CommerceException.badRequest("INVALID_DISPATCH", "Thông tin xuất kho không hợp lệ.");
        }
        if (key == null || !key.matches("[A-Za-z0-9_-]{8,64}")) {
            throw CommerceException.invalid(Map.of("idempotencyKey", "Idempotency-Key cần 8–64 ký tự chữ, số, _ hoặc -."));
        }
    }

    private static String cleanNote(String note) { return note == null ? "" : note.trim(); }
    private static CommerceException stockConflict() {
        return CommerceException.conflict("STOCK_RESERVATION_CONFLICT", "Hàng đã giữ hoặc tồn kho vừa thay đổi.");
    }
}
