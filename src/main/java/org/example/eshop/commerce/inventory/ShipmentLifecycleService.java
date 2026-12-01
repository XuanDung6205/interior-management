package org.example.eshop.commerce.inventory;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.cache.CommerceReadCache;
import org.example.eshop.commerce.inventory.InventoryResponses.ShipmentPage;
import org.example.eshop.commerce.inventory.InventoryResponses.ShipmentView;
import org.example.eshop.commerce.inventory.ShipmentLifecycleRepository.Balance;
import org.example.eshop.commerce.inventory.ShipmentLifecycleRepository.Line;
import org.example.eshop.commerce.inventory.ShipmentLifecycleRepository.OrderOwner;
import org.example.eshop.commerce.inventory.ShipmentLifecycleRepository.ShipmentRow;
import org.example.eshop.commerce.inventory.ShipmentLifecycleRepository.StatusChange;
import org.example.eshop.commerce.port.CurrentActorPort;
import org.example.eshop.commerce.order.OrderCompletionPolicy;
import org.example.eshop.commerce.order.OrderLifecycleService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@Transactional(readOnly = true)
public class ShipmentLifecycleService {
    private final ShipmentLifecycleRepository repository;
    private final CurrentActorPort actors;
    private final Clock clock;
    private final OrderCompletionPolicy completion;
    private final OrderLifecycleService orders;
    private final CommerceReadCache cache;

    public ShipmentLifecycleService(ShipmentLifecycleRepository repository, CurrentActorPort actors, Clock clock,
            OrderCompletionPolicy completion, OrderLifecycleService orders, CommerceReadCache cache) {
        this.repository = repository;
        this.actors = actors;
        this.clock = clock;
        this.completion = completion;
        this.orders = orders;
        this.cache = cache;
    }

    private static final Set<String> FILTERS = Set.of("IN_TRANSIT", "FAILED", "DELIVERED", "RETURNED");

    public ShipmentPage list(int page, int size, String status) {
        requireStaff();
        if (page < 0 || size < 1 || size > 100 || status != null && !status.isBlank() && !FILTERS.contains(status)) {
            throw CommerceException.badRequest("INVALID_PAGE", "Trang hoặc trạng thái vận đơn không hợp lệ.");
        }
        String filter = status == null || status.isBlank() ? null : status;
        long count = repository.countShipments(filter);
        var items = repository.findShipments(filter, size, (long) page * size);
        return new ShipmentPage(items, page, size, count, (int) Math.min(Integer.MAX_VALUE, (count + size - 1) / size));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ShipmentView changeStatus(long shipmentId, ShipmentStatusRequest request, String rawKey) {
        long actor = requireStaff();
        validate(shipmentId, request, rawKey);
        String key = "shipstatus:" + actor + ":" + rawKey;
        ShipmentRow snapshot = findShipment(shipmentId, false);
        OrderOwner owner = findOwner(snapshot.orderId(), false);
        if (owner.userId() == null) throw CommerceException.conflict("ORDER_UNAVAILABLE", "Đơn không có tài khoản sở hữu.");
        for (long userId : List.of(actor, owner.userId()).stream().distinct().sorted().toList()) {
            if (!repository.lockUser(userId)) {
                throw CommerceException.conflict("USER_UNAVAILABLE", "Tài khoản không còn tồn tại.");
            }
        }
        OrderOwner lockedOrder = findOwner(snapshot.orderId(), true);
        if (!owner.userId().equals(lockedOrder.userId())) throw CommerceException.conflict("ORDER_CHANGED", "Chủ đơn vừa thay đổi.");
        // Match shared lifecycle locking: users -> order -> coupon -> fulfillment evidence.
        if (lockedOrder.couponId() != null) {
            repository.lockCoupon(lockedOrder.couponId());
        }
        ShipmentRow shipment = findShipment(shipmentId, true);
        if (shipment.orderId() != lockedOrder.id()) throw CommerceException.conflict("SHIPMENT_CHANGED", "Vận đơn vừa thay đổi.");
        StatusChange previous = repository.findStatusChangeByKey(key).orElse(null);
        if (previous != null) {
            if (previous.shipmentId() != shipmentId || !previous.targetStatus().equals(request.targetStatus())
                    || !previous.reason().equals(request.reason().trim())) {
                throw CommerceException.conflict("IDEMPOTENCY_CONFLICT", "Mã yêu cầu đã dùng cho cập nhật giao hàng khác.");
            }
            return current(shipmentId, true);
        }
        if (!allowed(shipment.status(), request.targetStatus())) {
            throw CommerceException.conflict("SHIPMENT_STATUS_CONFLICT", "Không thể chuyển vận đơn sang trạng thái này.");
        }
        if (!"PROCESSING".equals(lockedOrder.status())) {
            throw CommerceException.conflict("ORDER_STATUS_CONFLICT", "Đơn không còn ở trạng thái giao hàng.");
        }
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        if ("RETURNED".equals(request.targetStatus())) restock(shipment, actor, now);
        int changed = repository.updateStatus(shipmentId, request.targetStatus(),
                "DELIVERED".equals(request.targetStatus()) ? now : null, now, shipment.status());
        if (changed != 1) throw CommerceException.conflict("SHIPMENT_CHANGED", "Vận đơn vừa thay đổi.");
        repository.insertStatusAudit(actor, shipmentId, shipment.status(), request.targetStatus(),
                request.reason().trim(), key, now);
        // Delivery evidence commits even while payment or requested installation is pending.
        if ("DELIVERED".equals(request.targetStatus())) repository.queueDeliveredNotification(clock, shipment.orderId(), shipmentId);
        // Only the shared lifecycle service may complete the order and append its audit/history.
        if ("DELIVERED".equals(request.targetStatus()) && completion.evaluate(shipment.orderId()).eligible()) {
            orders.transition(shipment.orderId(), "PROCESSING", "COMPLETED",
                    "Đã giao đủ hàng và hoàn tất thanh toán, lắp đặt theo yêu cầu.");
        }
        cache.evictAfterCommit(CommerceReadCache.DASHBOARD);
        return current(shipmentId, false);
    }

    private void restock(ShipmentRow shipment, long actor, LocalDateTime now) {
        repository.lockAllWarehousesShared();
        var lines = repository.lockShipmentLines(shipment.id());
        if (lines.isEmpty()) throw CommerceException.conflict("SHIPMENT_EMPTY", "Vận đơn không có hàng để nhập lại.");
        var totals = new LinkedHashMap<Long, Long>();
        for (Line line : lines) totals.merge(line.variantId(), (long) line.quantity(), Long::sum);
        for (var entry : totals.entrySet()) {
            Balance balance = repository.lockBalance(shipment.warehouseId(), entry.getKey())
                    .orElseThrow(() -> CommerceException.conflict("STOCK_CHANGED", "Không tìm thấy tồn kho của vận đơn."));
            if ((long) balance.onHand() + entry.getValue() > Integer.MAX_VALUE) {
                throw CommerceException.conflict("STOCK_LIMIT", "Tồn kho sau hoàn về vượt giới hạn.");
            }
            if (repository.addOnHand(shipment.warehouseId(), balance.variantId(), entry.getValue().intValue(), balance.version()) != 1) {
                throw CommerceException.conflict("STOCK_CHANGED", "Tồn kho vừa thay đổi.");
            }
        }
        for (Line line : lines) {
            repository.insertReturnMovement(shipment.warehouseId(), shipment.id(), line, actor, now);
        }
    }

    public ShipmentView view(long id, boolean replayed) { return current(id, replayed); }

    private ShipmentView current(long id, boolean replayed) {
        return repository.findView(id, replayed).orElseThrow(() -> CommerceException.notFound("Không tìm thấy vận đơn."));
    }

    private ShipmentRow findShipment(long id, boolean lock) {
        return repository.findShipment(id, lock).orElseThrow(() -> CommerceException.notFound("Không tìm thấy vận đơn."));
    }

    private OrderOwner findOwner(long orderId, boolean lock) {
        return repository.findOwner(orderId, lock).orElseThrow(() -> CommerceException.notFound("Không tìm thấy đơn."));
    }

    private static boolean allowed(String from, String to) {
        return "IN_TRANSIT".equals(from) && Set.of("DELIVERED", "FAILED").contains(to)
                || "FAILED".equals(from) && Set.of("IN_TRANSIT", "RETURNED").contains(to);
    }

    private long requireStaff() {
        var actor = actors.currentActor();
        if (actor.userId() == null || Set.of("ADMIN", "STAFF").stream().noneMatch(actor.roles()::contains)) {
            throw CommerceException.forbidden("Chỉ nhân viên hoặc quản trị viên được cập nhật vận đơn.");
        }
        return actor.userId();
    }

    private static void validate(long shipmentId, ShipmentStatusRequest request, String key) {
        if (shipmentId <= 0 || request == null || request.targetStatus() == null
                || !Set.of("DELIVERED", "FAILED", "IN_TRANSIT", "RETURNED")
                .contains(request.targetStatus()) || request.reason() == null || request.reason().isBlank()
                || request.reason().trim().length() > 1000) {
            throw CommerceException.badRequest("INVALID_SHIPMENT_STATUS", "Thông tin trạng thái giao hàng không hợp lệ.");
        }
        if (key == null || !key.matches("[A-Za-z0-9_-]{8,64}")) {
            throw CommerceException.invalid(Map.of("idempotencyKey", "Idempotency-Key cần 8–64 ký tự chữ, số, _ hoặc -."));
        }
    }
}
