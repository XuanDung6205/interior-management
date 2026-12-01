package org.example.eshop.commerce.inventory;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.cache.CommerceReadCache;
import org.example.eshop.commerce.inventory.InventoryReceiptRepository.Balance;
import org.example.eshop.commerce.inventory.InventoryReceiptRepository.ExistingReceipt;
import org.example.eshop.commerce.inventory.InventoryResponses.ReceiptPage;
import org.example.eshop.commerce.inventory.InventoryResponses.ReceiptView;
import org.example.eshop.commerce.inventory.InventoryResponses.WarehouseView;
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
public class InventoryReceiptService {
    private static final String KEY_PATTERN = "[A-Za-z0-9_-]{8,64}";
    private final InventoryReceiptRepository repository;
    private final CurrentActorPort actors;
    private final Clock clock;
    private final CommerceReadCache cache;

    public InventoryReceiptService(InventoryReceiptRepository repository, CurrentActorPort actors, Clock clock, CommerceReadCache cache) {
        this.repository = repository;
        this.actors = actors;
        this.clock = clock;
        this.cache = cache;
    }

    public List<WarehouseView> activeWarehouses() {
        requireStaff();
        return repository.findActiveWarehouses();
    }

    public ReceiptPage receipts(Long warehouseId, int page, int size) {
        requireStaff();
        if (page < 0 || size < 1 || size > 100 || (warehouseId != null && warehouseId <= 0)) {
            throw CommerceException.badRequest("INVALID_PAGE", "Trang, kích thước trang hoặc kho không hợp lệ.");
        }
        long total = repository.countReceipts(warehouseId);
        var items = repository.findReceipts(warehouseId, size, (long) page * size);
        return new ReceiptPage(items, page, size, total, (int) Math.min(Integer.MAX_VALUE, (total + size - 1) / size));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReceiptView receive(InventoryReceiptRequest request, String idempotencyKey) {
        long actorId = requireStaff();
        validate(request, idempotencyKey);
        String key = "receipt:" + actorId + ":" + idempotencyKey;
        // Serializing a staff member's receipts makes a repeated key safe even when
        // the first request is still committing. This also follows checkout's user-first lock order.
        if (!repository.lockUser(actorId)) {
            throw CommerceException.forbidden("Tài khoản không còn hoạt động.");
        }
        ExistingReceipt existing = repository.findReceiptByKey(key).orElse(null);
        if (existing != null) return replay(existing, request, actorId);

        var warehouse = repository.lockWarehouseShared(request.warehouseId())
                .orElseThrow(() -> CommerceException.notFound("Không tìm thấy kho."));
        if (!warehouse.active()) {
            throw CommerceException.conflict("WAREHOUSE_INACTIVE", "Kho đã ngừng hoạt động.");
        }
        var variant = repository.findVariant(request.variantId())
                .orElseThrow(() -> CommerceException.notFound("Không tìm thấy SKU."));
        if (!"ACTIVE".equals(variant.variantStatus()) || !"ACTIVE".equals(variant.productStatus())) {
            throw CommerceException.conflict("SKU_INACTIVE", "SKU đã ngừng bán; không thể nhập hàng mới.");
        }

        repository.ensureBalance(request.warehouseId(), request.variantId());
        Balance balance = repository.lockBalance(request.warehouseId(), request.variantId());
        if (balance == null || (long) balance.onHand() + request.quantity() > Integer.MAX_VALUE) {
            throw CommerceException.conflict("STOCK_LIMIT", "Số lượng sau nhập vượt giới hạn lưu trữ.");
        }
        int changed = repository.addOnHand(request.warehouseId(), request.variantId(), request.quantity(), balance.version());
        if (changed != 1) throw CommerceException.conflict("STOCK_CHANGED", "Tồn kho vừa thay đổi. Vui lòng thử lại.");

        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        long movementId = repository.insertReceipt(request.warehouseId(), request.variantId(), request.quantity(),
                request.referenceCode().trim(), key, request.reason().trim(), actorId, now);
        cache.evictAfterCommit(CommerceReadCache.DASHBOARD);
        return repository.view(movementId, false);
    }

    private ReceiptView replay(ExistingReceipt existing, InventoryReceiptRequest request, long actorId) {
        if (existing.performedBy() != actorId || existing.warehouseId() != request.warehouseId()
                || existing.variantId() != request.variantId() || existing.quantity() != request.quantity()
                || !existing.referenceCode().equals(request.referenceCode().trim())
                || !existing.reason().equals(request.reason().trim())) {
            throw CommerceException.conflict("IDEMPOTENCY_CONFLICT", "Mã yêu cầu đã dùng cho một phiếu nhập khác.");
        }
        return repository.view(existing.id(), true);
    }

    private long requireStaff() {
        var actor = actors.currentActor();
        if (actor.userId() == null || Set.of("ADMIN", "STAFF").stream().noneMatch(actor.roles()::contains)) {
            throw CommerceException.forbidden("Chỉ nhân viên kho hoặc quản trị viên được nhập hàng.");
        }
        return actor.userId();
    }

    private static void validate(InventoryReceiptRequest request, String key) {
        if (request == null || request.warehouseId() == null || request.warehouseId() <= 0
                || request.variantId() == null || request.variantId() <= 0
                || request.quantity() == null || request.quantity() <= 0
                || request.referenceCode() == null || request.referenceCode().isBlank()
                || request.referenceCode().trim().length() > 100
                || request.reason() == null || request.reason().isBlank()
                || request.reason().trim().length() > 1000) {
            throw CommerceException.badRequest("INVALID_RECEIPT", "Thông tin phiếu nhập không hợp lệ.");
        }
        if (key == null || !key.matches(KEY_PATTERN)) {
            throw CommerceException.invalid(Map.of("idempotencyKey", "Idempotency-Key cần 8–64 ký tự chữ, số, _ hoặc -."));
        }
    }
}
