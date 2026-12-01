package org.example.eshop.commerce.inventory;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.cache.CommerceReadCache;
import org.example.eshop.commerce.inventory.InventoryResponses.*;
import org.example.eshop.commerce.inventory.StockOperationsRepository.Balance;
import org.example.eshop.commerce.inventory.StockOperationsRepository.Movement;
import org.example.eshop.commerce.inventory.StockOperationsRepository.Warehouse;
import org.example.eshop.commerce.port.CurrentActorPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@Transactional(readOnly = true)
public class StockOperationsService {
    private final StockOperationsRepository repository;
    private final CurrentActorPort actors;
    private final Clock clock;
    private final CommerceReadCache cache;

    public StockOperationsService(StockOperationsRepository repository, CurrentActorPort actors, Clock clock, CommerceReadCache cache) {
        this.repository = repository;
        this.actors = actors;
        this.clock = clock;
        this.cache = cache;
    }


    public StockBalanceView balance(long warehouseId, long variantId) {
        requireStaff();
        if (warehouseId <= 0 || variantId <= 0) {
            throw CommerceException.badRequest("INVALID_BALANCE", "Kho hoặc SKU không hợp lệ.");
        }
        return currentBalance(warehouseId, variantId);
    }

    public MovementPage movements(Long warehouseId, int page, int size) {
        requireStaff();
        if (page < 0 || size < 1 || size > 100 || (warehouseId != null && warehouseId <= 0)) {
            throw CommerceException.badRequest("INVALID_PAGE", "Trang, kích thước trang hoặc kho không hợp lệ.");
        }
        long total = repository.countMovements(warehouseId);
        var items = repository.findMovements(warehouseId, size, (long) page * size);
        return new MovementPage(items, page, size, total, (int) Math.min(Integer.MAX_VALUE, (total + size - 1) / size));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdjustmentView adjust(StockAdjustmentRequest request, String rawKey) {
        long actor = requireStaff();
        validateAdjustment(request, rawKey);
        String key = "adjust:" + actor + ":" + rawKey;
        lockActor(actor);
        Movement previous = repository.findMovementByKey(key).orElse(null);
        if (previous != null) {
            if (!matches(previous, request.warehouseId(), request.variantId(), "ADJUSTMENT",
                    request.quantityDelta(), request.referenceCode(), request.reason(), actor)) throw keyConflict();
            return new AdjustmentView(previous.id(), previous.delta(),
                    currentBalance(previous.warehouse(), previous.variant()), true);
        }
        lockWarehouses(List.of(request.warehouseId()));
        requireVariant(request.variantId());
        repository.ensureBalance(request.warehouseId(), request.variantId());
        Balance balance = repository.lockBalance(request.warehouseId(), request.variantId());
        long next = (long) balance.onHand() + request.quantityDelta();
        if (next < balance.reserved()) throw CommerceException.conflict("STOCK_RESERVED",
                "Không thể giảm tồn dưới số lượng đang giữ cho đơn hàng.");
        if (next > Integer.MAX_VALUE) throw CommerceException.conflict("STOCK_LIMIT", "Tồn kho vượt giới hạn lưu trữ.");
        updateBalance(balance, request.quantityDelta());
        long movementId = insertMovement(request.warehouseId(), request.variantId(), "ADJUSTMENT",
                request.quantityDelta(), request.referenceCode(), key, request.reason(), actor);
        cache.evictAfterCommit(CommerceReadCache.DASHBOARD);
        return new AdjustmentView(movementId, request.quantityDelta(),
                currentBalance(request.warehouseId(), request.variantId()), false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransferView transfer(StockTransferRequest request, String rawKey) {
        long actor = requireStaff();
        validateTransfer(request, rawKey);
        String base = "transfer:" + actor + ":" + rawKey;
        String outKey = base + ":out";
        String inKey = base + ":in";
        lockActor(actor);
        Movement previousOut = repository.findMovementByKey(outKey).orElse(null);
        Movement previousIn = repository.findMovementByKey(inKey).orElse(null);
        if (previousOut != null || previousIn != null) {
            if (previousOut == null || previousIn == null
                    || !matches(previousOut, request.sourceWarehouseId(), request.variantId(), "TRANSFER_OUT",
                            -request.quantity(), request.referenceCode(), request.reason(), actor)
                    || !matches(previousIn, request.destinationWarehouseId(), request.variantId(), "TRANSFER_IN",
                            request.quantity(), request.referenceCode(), request.reason(), actor)) throw keyConflict();
            return new TransferView(previousOut.id(), previousIn.id(), request.quantity(),
                    currentBalance(request.sourceWarehouseId(), request.variantId()),
                    currentBalance(request.destinationWarehouseId(), request.variantId()), true);
        }
        List<Long> warehouses = List.of(request.sourceWarehouseId(), request.destinationWarehouseId())
                .stream().sorted().toList();
        lockWarehouses(warehouses);
        requireVariant(request.variantId());
        for (long warehouse : warehouses) repository.ensureBalance(warehouse, request.variantId());
        Balance first = repository.lockBalance(warehouses.get(0), request.variantId());
        Balance second = repository.lockBalance(warehouses.get(1), request.variantId());
        Balance source = first.warehouse() == request.sourceWarehouseId() ? first : second;
        Balance destination = first.warehouse() == request.destinationWarehouseId() ? first : second;
        if (source.available() < request.quantity()) throw CommerceException.conflict("STOCK_UNAVAILABLE",
                "Kho nguồn không đủ hàng khả dụng để chuyển.");
        if ((long) destination.onHand() + request.quantity() > Integer.MAX_VALUE) {
            throw CommerceException.conflict("STOCK_LIMIT", "Tồn kho đích vượt giới hạn lưu trữ.");
        }
        // Balance locks are acquired in warehouse ID order; both updates and movement
        // rows commit together, so an interrupted transfer never leaves a one-sided stock change.
        updateBalance(source, -request.quantity());
        updateBalance(destination, request.quantity());
        long outId = insertMovement(source.warehouse(), request.variantId(), "TRANSFER_OUT",
                -request.quantity(), request.referenceCode(), outKey, request.reason(), actor);
        long inId = insertMovement(destination.warehouse(), request.variantId(), "TRANSFER_IN",
                request.quantity(), request.referenceCode(), inKey, request.reason(), actor);
        cache.evictAfterCommit(CommerceReadCache.DASHBOARD);
        return new TransferView(outId, inId, request.quantity(),
                currentBalance(source.warehouse(), request.variantId()),
                currentBalance(destination.warehouse(), request.variantId()), false);
    }

    private long requireStaff() {
        var actor = actors.currentActor();
        if (actor.userId() == null || Set.of("ADMIN", "STAFF").stream().noneMatch(actor.roles()::contains)) {
            throw CommerceException.forbidden("Chỉ nhân viên kho hoặc quản trị viên được thay đổi tồn kho.");
        }
        return actor.userId();
    }

    private void lockActor(long actor) {
        if (!repository.lockUser(actor)) {
            throw CommerceException.forbidden("Tài khoản không còn hoạt động.");
        }
    }

    private void lockWarehouses(List<Long> ids) {
        List<Warehouse> found = repository.lockWarehousesShared(ids);
        if (found.size() != ids.size()) throw CommerceException.notFound("Không tìm thấy kho.");
        if (found.stream().anyMatch(warehouse -> !warehouse.active())) {
            throw CommerceException.conflict("WAREHOUSE_INACTIVE", "Kho đã ngừng hoạt động.");
        }
    }

    private void requireVariant(long variantId) {
        if (!repository.variantExists(variantId)) {
            throw CommerceException.notFound("Không tìm thấy SKU.");
        }
    }

    private void updateBalance(Balance balance, int delta) {
        if (repository.updateOnHand(balance, delta) != 1) {
            throw CommerceException.conflict("STOCK_CHANGED", "Tồn kho vừa thay đổi. Vui lòng thử lại.");
        }
    }

    private long insertMovement(long warehouseId, long variantId, String type, int delta,
                                String reference, String key, String reason, long actor) {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        return repository.insertMovement(warehouseId, variantId, type, delta, reference.trim(), key, reason.trim(), actor, now);
    }

    private StockBalanceView currentBalance(long warehouseId, long variantId) {
        return repository.findBalanceView(warehouseId, variantId)
                .orElseThrow(() -> CommerceException.notFound("Không tìm thấy kho hoặc SKU."));
    }

    private static boolean matches(Movement movement, long warehouseId, long variantId, String type,
                                   int delta, String reference, String reason, long actor) {
        return movement.warehouse() == warehouseId && movement.variant() == variantId
                && movement.type().equals(type) && movement.delta() == delta && movement.actor() == actor
                && movement.reference().equals(reference.trim()) && movement.reason().equals(reason.trim());
    }

    private static void validateFields(String key, String reference, String reason) {
        if (key == null || !key.matches("[A-Za-z0-9_-]{8,64}")) {
            throw CommerceException.invalid(Map.of("idempotencyKey", "Idempotency-Key cần 8–64 ký tự chữ, số, _ hoặc -."));
        }
        if (reference == null || reference.isBlank() || reference.trim().length() > 100
                || reason == null || reason.isBlank() || reason.trim().length() > 1000) {
            throw CommerceException.badRequest("INVALID_STOCK_OPERATION", "Mã chứng từ hoặc lý do không hợp lệ.");
        }
    }

    private static void validateAdjustment(StockAdjustmentRequest request, String key) {
        if (request == null || request.warehouseId() == null || request.warehouseId() <= 0
                || request.variantId() == null || request.variantId() <= 0
                || request.quantityDelta() == null || request.quantityDelta() == 0) {
            throw CommerceException.badRequest("INVALID_ADJUSTMENT", "Thông tin điều chỉnh tồn không hợp lệ.");
        }
        validateFields(key, request.referenceCode(), request.reason());
    }

    private static void validateTransfer(StockTransferRequest request, String key) {
        if (request == null || request.sourceWarehouseId() == null || request.sourceWarehouseId() <= 0
                || request.destinationWarehouseId() == null || request.destinationWarehouseId() <= 0
                || request.sourceWarehouseId().equals(request.destinationWarehouseId())
                || request.variantId() == null || request.variantId() <= 0
                || request.quantity() == null || request.quantity() <= 0) {
            throw CommerceException.badRequest("INVALID_TRANSFER", "Thông tin chuyển kho không hợp lệ.");
        }
        validateFields(key, request.referenceCode(), request.reason());
    }

    private static CommerceException keyConflict() {
        return CommerceException.conflict("IDEMPOTENCY_CONFLICT", "Mã yêu cầu đã dùng cho thao tác kho khác.");
    }
}
