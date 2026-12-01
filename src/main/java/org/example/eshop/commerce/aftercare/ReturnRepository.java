package org.example.eshop.commerce.aftercare;

import org.example.eshop.commerce.order.OrderStore;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;

/**
 * SQL for returns (request, decision, receipt and restock) and installation completion.
 * Methods named lock* use FOR UPDATE or LOCK IN SHARE MODE and must run inside the caller's
 * transaction, after the order lock. Rows are maps from {@link OrderStore#rows}.
 */
@Repository
public class ReturnRepository {
    private final OrderStore store;

    public ReturnRepository(OrderStore store) {
        this.store = store;
    }

    // ---- Order and items

    /** Order header owned by this user; throws 404 otherwise. */
    public Map<String,Object> findOwnedOrder(long orderId, long userId) { return store.owned(orderId, userId, false); }

    /** Order header; throws 404 when missing. */
    public Map<String,Object> findOrder(long orderId) { return store.find(orderId, false); }

    /** Order lines with delivered and already-claimed quantities (as decimals; the service converts them). */
    public List<Map<String,Object>> findItemsWithReturnableQuantities(long orderId) {
        return store.rows("""
            SELECT oi.id,oi.sku,oi.product_name AS productName,oi.quantity,oi.warranty_months AS warrantyMonths,
              (SELECT COALESCE(SUM(si.quantity),0) FROM shipment_items si JOIN shipments s ON s.id=si.shipment_id AND s.order_id=si.order_id
                WHERE si.order_item_id=oi.id AND si.order_id=oi.order_id AND s.status='DELIVERED' AND s.delivered_at IS NOT NULL) AS deliveredQuantity,
              (SELECT COALESCE(SUM(ri.quantity),0) FROM return_items ri JOIN return_requests rr ON rr.id=ri.return_request_id AND rr.order_id=ri.order_id
                WHERE ri.order_item_id=oi.id AND ri.order_id=oi.order_id AND rr.status IN ('REQUESTED','APPROVED','IN_TRANSIT','RECEIVED','COMPLETED')) AS claimedQuantity
            FROM order_items oi WHERE oi.order_id=? ORDER BY oi.id
            """, orderId);
    }

    /**
     * Fingerprint stored in the audit log the first time this action happened to the entity, or null.
     * Action names and the JSON property are fixed constants from the service, never request input.
     */
    public String findProofFingerprint(long orderId, String actions, String property, long entityId) {
        var rows = store.jdbc().queryForList("SELECT JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.fingerprint')) FROM audit_logs WHERE entity_type='ORDER' AND entity_id=? AND action IN ('" + actions + "') AND JSON_UNQUOTE(JSON_EXTRACT(after_data,'$." + property + "'))=? ORDER BY id LIMIT 1",
                String.class, Long.toString(orderId), Long.toString(entityId));
        return rows.isEmpty() ? null : rows.get(0);
    }

    // ---- Return requests

    /** Keys id, orderId, reason, resolution. */
    public List<Map<String,Object>> findReturnByNumber(String returnNumber) {
        return store.rows("SELECT id,order_id AS orderId,reason,resolution FROM return_requests WHERE return_number=?", returnNumber);
    }

    /** Keys orderItemId, quantity, by order item. */
    public List<Map<String,Object>> findReturnIntent(long returnId) {
        return store.rows("SELECT order_item_id AS orderItemId,quantity FROM return_items WHERE return_request_id=? ORDER BY order_item_id", returnId);
    }

    /** Returns the new return request id. */
    public long insertReturn(String returnNumber, long orderId, long requestedBy, String reason, String resolution, LocalDateTime now) {
        return store.insert("INSERT INTO return_requests(return_number,order_id,requested_by,status,reason,resolution,requested_at,updated_at) VALUES(?,?,?,'REQUESTED',?,?,?,?)",
                returnNumber, orderId, requestedBy, reason, resolution, now, now);
    }

    public void insertReturnItem(long returnId, long orderId, long orderItemId, int quantity, String reason) {
        store.jdbc().update("INSERT INTO return_items(return_request_id,order_id,order_item_id,quantity,reason) VALUES(?,?,?,?,?)", returnId, orderId, orderItemId, quantity, reason);
    }

    public Optional<Long> findOrderIdOfReturn(long returnId) {
        return store.jdbc().queryForList("SELECT order_id FROM return_requests WHERE id=?", Long.class, returnId).stream().findFirst();
    }

    /** Keys id, returnNumber, status, approvedBy. */
    public Optional<Map<String,Object>> lockReturn(long returnId, long orderId) {
        return store.rows("SELECT id,return_number AS returnNumber,status,approved_by AS approvedBy FROM return_requests WHERE id=? AND order_id=? FOR UPDATE", returnId, orderId)
                .stream().findFirst();
    }

    /** approvedBy is set only for APPROVED; resolvedAt only for REJECTED. */
    public void decideReturn(long returnId, String status, String staffNote, Long approvedBy, LocalDateTime resolvedAt, LocalDateTime now) {
        store.jdbc().update("UPDATE return_requests SET status=?,staff_note=?,approved_by=?,resolved_at=?,updated_at=? WHERE id=?", status, staffNote, approvedBy, resolvedAt, now, returnId);
    }

    /** Keys id, orderItemId, quantity, variantId. */
    public List<Map<String,Object>> lockReturnLines(long returnId) {
        return store.rows("SELECT ri.id,ri.order_item_id AS orderItemId,ri.quantity,oi.variant_id AS variantId FROM return_items ri JOIN order_items oi ON oi.id=ri.order_item_id AND oi.order_id=ri.order_id WHERE ri.return_request_id=? ORDER BY ri.id FOR UPDATE", returnId);
    }

    public String findResolution(long returnId) {
        return store.jdbc().queryForObject("SELECT resolution FROM return_requests WHERE id=?", String.class, returnId);
    }

    public void recordReceivedLine(long returnItemId, int received, int restocked, String conditionNote) {
        store.jdbc().update("UPDATE return_items SET received_quantity=?,restocked_quantity=?,condition_note=? WHERE id=?", received, restocked, conditionNote, returnItemId);
    }

    public void markReturnReceived(long returnId, LocalDateTime now) {
        store.jdbc().update("UPDATE return_requests SET status='RECEIVED',resolved_at=?,updated_at=? WHERE id=?", now, now, returnId);
    }

    /** Exchange or repair work for a received line. */
    public void insertServiceTicket(long returnItemId, String resolution, int quantity, long variantId, LocalDateTime now) {
        store.jdbc().update("INSERT INTO return_service_tickets(return_item_id,resolution,quantity,variant_id,status,updated_at) VALUES(?,?,?,?,'PENDING',?)",
                returnItemId, resolution, quantity, variantId, now);
    }

    /** Returns of the order, newest first. */
    public List<Map<String,Object>> findReturns(long orderId) {
        return store.rows("SELECT id,return_number AS returnNumber,status,resolution,reason,requested_at AS requestedAt,approved_by AS approvedBy,staff_note AS staffNote FROM return_requests WHERE order_id=? ORDER BY id DESC", orderId);
    }

    public List<Map<String,Object>> findReturnLines(long returnId) {
        return store.rows("SELECT ri.id,ri.order_item_id AS orderItemId,oi.sku,oi.product_name AS productName,ri.quantity,ri.received_quantity AS receivedQuantity,ri.restocked_quantity AS restockedQuantity,ri.condition_note AS conditionNote FROM return_items ri JOIN order_items oi ON oi.id=ri.order_item_id AND oi.order_id=ri.order_id WHERE ri.return_request_id=? ORDER BY ri.id", returnId);
    }

    // ---- Restock

    /** Shared locks on every warehouse; each entry is (id, active). Taken before any balance lock. */
    public List<Entry<Long,Boolean>> lockWarehousesShared() {
        return store.jdbc().query("SELECT id,is_active FROM warehouses ORDER BY id LOCK IN SHARE MODE", (rs, n) -> Map.entry(rs.getLong(1), rs.getBoolean(2)));
    }

    /** Creates the balance row if needed, then locks it; keys onHand, version. */
    public Map<String,Object> lockOrCreateBalance(long warehouseId, long variantId) {
        store.jdbc().update("INSERT INTO inventory_balances(warehouse_id,variant_id,on_hand_quantity) VALUES(?,?,0) ON DUPLICATE KEY UPDATE warehouse_id=VALUES(warehouse_id)", warehouseId, variantId);
        return store.rows("SELECT on_hand_quantity AS onHand,version FROM inventory_balances WHERE warehouse_id=? AND variant_id=? FOR UPDATE", warehouseId, variantId).get(0);
    }

    /** Adds quantity if the version is unchanged. Returns rows changed. */
    public int addReturnedStock(long warehouseId, long variantId, long quantity, long version) {
        return store.jdbc().update("UPDATE inventory_balances SET on_hand_quantity=on_hand_quantity+?,version=version+1 WHERE warehouse_id=? AND variant_id=? AND version=?",
                quantity, warehouseId, variantId, version);
    }

    public void insertReturnMovement(long warehouseId, long variantId, long orderItemId, int quantity, Object returnNumber, long returnItemId, long actor, LocalDateTime now) {
        store.jdbc().update("INSERT INTO inventory_movements(warehouse_id,variant_id,order_item_id,movement_type,quantity_delta,reference_code,idempotency_key,reason,performed_by,created_at) VALUES(?,?,?,'RETURN',?,?,?,?,?,?)",
                warehouseId, variantId, orderItemId, quantity, returnNumber, "return-item:" + returnItemId, "Nhận lại hàng trả " + returnNumber, actor, now);
    }

    // ---- Installation

    public Optional<Long> findOrderIdOfShipment(long shipmentId) {
        return store.jdbc().queryForList("SELECT order_id FROM shipments WHERE id=?", Long.class, shipmentId).stream().findFirst();
    }

    /** Locks the order's coupon, if any; completion may need it. */
    public void lockOrderCoupon(long orderId) {
        store.jdbc().queryForList("SELECT c.id FROM coupons c JOIN orders o ON o.coupon_id=c.id WHERE o.id=? FOR UPDATE", Long.class, orderId);
    }

    /** Keys id, status, installationRequired, installationStatus, deliveredAt. */
    public Optional<Map<String,Object>> lockShipment(long shipmentId, long orderId) {
        return store.rows("SELECT id,status,installation_required AS installationRequired,installation_status AS installationStatus,delivered_at AS deliveredAt FROM shipments WHERE id=? AND order_id=? FOR UPDATE", shipmentId, orderId)
                .stream().findFirst();
    }

    /** Keeps an installer already assigned; otherwise records the staff member who completed it. */
    public void completeInstallation(long shipmentId, long actor, LocalDateTime now) {
        store.jdbc().update("UPDATE shipments SET installation_status='COMPLETED',installation_completed_at=?,installation_staff_id=COALESCE(installation_staff_id,?),updated_at=? WHERE id=?", now, actor, now, shipmentId);
    }

    public List<Map<String,Object>> findShipments(long orderId) {
        return store.rows("SELECT s.id,s.status,s.installation_required AS installationRequired,s.installation_status AS installationStatus,s.installation_completed_at AS installationCompletedAt,s.installation_staff_id AS installerUserId,u.full_name AS installerName,s.delivered_at AS deliveredAt FROM shipments s LEFT JOIN users u ON u.id=s.installation_staff_id WHERE s.order_id=? ORDER BY s.id", orderId);
    }
}
