package org.example.eshop.commerce.inventory;

import java.util.List;

/** DTOs returned by the inventory, dispatch and shipment APIs. Times are ISO-8601 strings in UTC. */
public final class InventoryResponses {
    private InventoryResponses() {}

    // Receipts
    public record WarehouseView(long id, String code, String name) {}
    public record ReceiptEntry(long id, long warehouseId, String warehouseCode, long variantId,
                               String sku, int quantity, String referenceCode, String reason,
                               long performedBy, String createdAt) {}
    public record ReceiptPage(List<ReceiptEntry> items, int page, int size, long totalElements, int totalPages) {}
    public record ReceiptView(long movementId, long warehouseId, String warehouseCode, long variantId,
                              String sku, int receivedQuantity, int onHandQuantity, int reservedQuantity,
                              int availableQuantity, String referenceCode, String createdAt, boolean replayed) {}

    // Stock operations
    public record StockBalanceView(long warehouseId, String warehouseCode, long variantId, String sku,
                                   int onHandQuantity, int reservedQuantity, int availableQuantity) {}
    public record AdjustmentView(long movementId, int quantityDelta, StockBalanceView balance, boolean replayed) {}
    public record TransferView(long outMovementId, long inMovementId, int quantity,
                               StockBalanceView source, StockBalanceView destination, boolean replayed) {}
    public record MovementView(long id, String type, long warehouseId, String warehouseCode, long variantId,
                               String sku, int quantityDelta, String referenceCode, String reason,
                               long performedBy, String createdAt) {}
    public record MovementPage(List<MovementView> items, int page, int size, long totalElements, int totalPages) {}

    // Dispatch
    public record HoldView(long reservationId, long orderItemId, long warehouseId, String warehouseCode,
                           String sku, int quantity, int fulfilledQuantity, int releasedQuantity, int remainingQuantity) {}
    public record DispatchPreview(long orderId, String orderNumber, String status, List<HoldView> holds) {}
    public record QueueItem(long orderId, String orderNumber, String status, int remainingQuantity) {}
    public record QueuePage(List<QueueItem> items, int page, int size, long totalElements, int totalPages) {}
    public record DispatchItem(long orderItemId, String sku, int quantity) {}
    public record DispatchResult(long shipmentId, long orderId, long warehouseId, String status,
                                 String carrier, String trackingNumber, List<DispatchItem> items, boolean replayed) {}

    // Shipments
    public record ShipmentView(long id, long orderId, String orderNumber, long warehouseId,
            String warehouseCode, String carrier, String trackingNumber, String status,
            String shippedAt, String deliveredAt, String scheduledFrom, String scheduledTo,
            boolean installationRequired, String installationStatus, String installationScheduledAt,
            Long installerUserId, String installerName, boolean replayed) {}
    public record ShipmentPage(List<ShipmentView> items, int page, int size, long totalElements, int totalPages) {}
}
