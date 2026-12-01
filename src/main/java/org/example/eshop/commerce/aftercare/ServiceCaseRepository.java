package org.example.eshop.commerce.aftercare;

import org.example.eshop.commerce.order.OrderStore;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * SQL for warranty cases and the exchange/repair tickets created from received returns.
 * Methods named lock* use FOR UPDATE and must run inside the caller's transaction, after the order lock.
 */
@Repository
public class ServiceCaseRepository {
    private final OrderStore store;

    public ServiceCaseRepository(OrderStore store) {
        this.store = store;
    }

    /** Order header owned by this user; throws 404 otherwise. */
    public Map<String,Object> findOwnedOrder(long orderId, long userId) { return store.owned(orderId, userId, false); }

    /** Active ADMIN or STAFF account. */
    public boolean isActiveStaff(long userId) {
        return !store.jdbc().queryForList("""
                SELECT u.id FROM users u WHERE u.id=? AND u.status='ACTIVE' AND EXISTS (
                  SELECT 1 FROM user_roles ur JOIN roles r ON r.id=ur.role_id
                  WHERE ur.user_id=u.id AND r.code IN ('ADMIN','STAFF'))
                """, Long.class, userId).isEmpty();
    }

    // ---- Warranty cases

    public List<Map<String,Object>> findWarranties(long orderId) {
        return store.rows("""
                SELECT wc.id,wc.case_number AS caseNumber,wc.order_item_id AS orderItemId,
                  oi.product_name AS productName,oi.sku,wc.quantity,wc.issue_description AS issueDescription,
                  wc.contact_name AS contactName,wc.contact_phone AS contactPhone,
                  wc.service_address AS serviceAddress,wc.status,wc.assigned_to AS assigneeId,
                  u.full_name AS assigneeName,wc.scheduled_at AS scheduledAt,
                  wc.resolution_note AS resolutionNote,wc.requested_at AS requestedAt,
                  wc.resolved_at AS resolvedAt
                FROM warranty_requests wc JOIN order_items oi ON oi.id=wc.order_item_id
                LEFT JOIN users u ON u.id=wc.assigned_to WHERE wc.order_id=? ORDER BY wc.id DESC
                """, orderId);
    }

    /** Keys id, orderId, itemId, quantity, issue, name, phone, address. */
    public List<Map<String,Object>> findWarrantyByNumber(String caseNumber) {
        return store.rows("SELECT id,order_id AS orderId,order_item_id AS itemId,quantity,issue_description AS issue,contact_name AS name,contact_phone AS phone,service_address AS address FROM warranty_requests WHERE case_number=?", caseNumber);
    }

    /** Keys id, quantity, months; empty when the item is not on this order. */
    public List<Map<String,Object>> findOrderItem(long orderItemId, long orderId) {
        return store.rows("SELECT id,quantity,warranty_months AS months FROM order_items WHERE id=? AND order_id=?", orderItemId, orderId);
    }

    /** Delivered quantity of the item, and how much of it was delivered on or after eligibleSince. */
    public Map<String,Object> findDeliveredQuantities(long orderItemId, long orderId, LocalDateTime eligibleSince) {
        return store.rows("""
                SELECT COALESCE(SUM(si.quantity),0) AS quantity,
                  COALESCE(SUM(CASE WHEN s.delivered_at>=? THEN si.quantity ELSE 0 END),0) AS eligibleQuantity
                FROM shipment_items si JOIN shipments s ON s.id=si.shipment_id
                WHERE si.order_item_id=? AND s.order_id=? AND s.status='DELIVERED' AND s.delivered_at IS NOT NULL
                """, eligibleSince, orderItemId, orderId).get(0);
    }

    /** Quantity of this item in warranty cases that are still open. */
    public int countOpenWarrantyQuantity(long orderItemId) {
        return store.jdbc().queryForObject("SELECT COALESCE(SUM(quantity),0) FROM warranty_requests WHERE order_item_id=? AND status IN ('REQUESTED','APPROVED','IN_PROGRESS')", Integer.class, orderItemId);
    }

    /** Returns the new warranty case id. */
    public long insertWarranty(String caseNumber, long orderId, long orderItemId, long requestedBy, int quantity,
                               String issue, String name, String phone, String address, LocalDateTime now) {
        return store.insert("""
                INSERT INTO warranty_requests(case_number,order_id,order_item_id,requested_by,quantity,
                  issue_description,contact_name,contact_phone,service_address,status,requested_at,updated_at)
                VALUES(?,?,?,?,?,?,?,?,?,'REQUESTED',?,?)
                """, caseNumber, orderId, orderItemId, requestedBy, quantity, issue, name, phone, address, now, now);
    }

    public Optional<Long> findOrderIdOfWarranty(long warrantyId) {
        return store.jdbc().queryForList("SELECT order_id FROM warranty_requests WHERE id=?", Long.class, warrantyId).stream().findFirst();
    }

    /** Keys status, assigneeId. */
    public Map<String,Object> lockWarranty(long warrantyId, long orderId) {
        return store.rows("SELECT status,assigned_to AS assigneeId FROM warranty_requests WHERE id=? AND order_id=? FOR UPDATE", warrantyId, orderId).get(0);
    }

    /** A null assignee or schedule keeps the stored value. */
    public void updateWarranty(long warrantyId, String status, Long assignee, LocalDateTime scheduledAt, String note, LocalDateTime resolvedAt, LocalDateTime now) {
        store.jdbc().update("UPDATE warranty_requests SET status=?,assigned_to=COALESCE(?,assigned_to),scheduled_at=COALESCE(?,scheduled_at),resolution_note=?,resolved_at=?,updated_at=? WHERE id=?",
                status, assignee, scheduledAt, note, resolvedAt, now, warrantyId);
    }

    // ---- Exchange and repair tickets

    public List<Map<String,Object>> findTickets(long orderId) {
        return store.rows("""
                SELECT t.id,t.return_item_id AS returnItemId,rr.id AS returnId,
                  rr.return_number AS returnNumber,t.resolution,t.quantity,oi.sku,
                  oi.product_name AS productName,t.status,t.assigned_to AS assigneeId,
                  u.full_name AS assigneeName,t.warehouse_id AS warehouseId,
                  t.carrier,t.tracking_number AS trackingNumber,t.service_note AS serviceNote,
                  t.dispatched_at AS dispatchedAt,t.completed_at AS completedAt
                FROM return_service_tickets t JOIN return_items ri ON ri.id=t.return_item_id
                JOIN return_requests rr ON rr.id=ri.return_request_id
                JOIN order_items oi ON oi.id=ri.order_item_id
                LEFT JOIN users u ON u.id=t.assigned_to
                WHERE rr.order_id=? ORDER BY t.id DESC
                """, orderId);
    }

    public Optional<Long> findOrderIdOfTicket(long ticketId) {
        return store.jdbc().queryForList("""
                SELECT rr.order_id FROM return_service_tickets t
                JOIN return_items ri ON ri.id=t.return_item_id JOIN return_requests rr ON rr.id=ri.return_request_id
                WHERE t.id=?
                """, Long.class, ticketId).stream().findFirst();
    }

    /** Keys id, resolution, status, quantity, variantId. */
    public Map<String,Object> lockTicket(long ticketId) {
        return store.rows("SELECT id,resolution,status,quantity,variant_id AS variantId FROM return_service_tickets WHERE id=? FOR UPDATE", ticketId).get(0);
    }

    public void startTicket(long ticketId, String status, long assignee, String note, LocalDateTime now) {
        store.jdbc().update("UPDATE return_service_tickets SET status=?,assigned_to=?,service_note=?,updated_at=? WHERE id=?", status, assignee, note, now, ticketId);
    }

    public boolean isActiveWarehouse(long warehouseId) {
        return !store.jdbc().queryForList("SELECT id FROM warehouses WHERE id=? AND is_active=1", Long.class, warehouseId).isEmpty();
    }

    /** Keys onHand, reserved, version; empty when the SKU was never stocked there. */
    public List<Map<String,Object>> lockBalance(long warehouseId, long variantId) {
        return store.rows("SELECT on_hand_quantity AS onHand,reserved_quantity AS reserved,version FROM inventory_balances WHERE warehouse_id=? AND variant_id=? FOR UPDATE", warehouseId, variantId);
    }

    /** Takes quantity out of on-hand stock if the version is unchanged. Returns rows changed. */
    public int takeReplacementStock(long warehouseId, long variantId, long quantity, long version) {
        return store.jdbc().update("UPDATE inventory_balances SET on_hand_quantity=on_hand_quantity-?,version=version+1 WHERE warehouse_id=? AND variant_id=? AND version=?",
                quantity, warehouseId, variantId, version);
    }

    public void insertReplacementMovement(long warehouseId, long variantId, long quantity, long ticketId, String note, long actor, LocalDateTime now) {
        store.jdbc().update("INSERT INTO inventory_movements(warehouse_id,variant_id,movement_type,quantity_delta,reference_code,idempotency_key,reason,performed_by,created_at) VALUES(?,?,'SHIPMENT',?,?,?,?,?,?)",
                warehouseId, variantId, -quantity, "SR-" + ticketId, "service-ticket:" + ticketId, note, actor, now);
    }

    public void dispatchTicket(long ticketId, String status, long warehouseId, String carrier, String tracking, String note, LocalDateTime now) {
        store.jdbc().update("UPDATE return_service_tickets SET status=?,warehouse_id=?,carrier=?,tracking_number=?,service_note=?,dispatched_at=?,updated_at=? WHERE id=?",
                status, warehouseId, carrier, tracking, note, now, now, ticketId);
    }

    public void completeTicket(long ticketId, String status, String note, LocalDateTime now) {
        store.jdbc().update("UPDATE return_service_tickets SET status=?,service_note=?,completed_at=?,updated_at=? WHERE id=?", status, note, now, now, ticketId);
    }

    /** Tickets of the same return request that are not completed yet. */
    public Integer countOpenTicketsOfSameReturn(long ticketId) {
        return store.jdbc().queryForObject("""
                SELECT COUNT(*) FROM return_service_tickets t JOIN return_items ri ON ri.id=t.return_item_id
                WHERE ri.return_request_id=(SELECT return_request_id FROM return_items WHERE id=(SELECT return_item_id FROM return_service_tickets WHERE id=?))
                  AND t.status<>'COMPLETED'
                """, Integer.class, ticketId);
    }

    public void completeReturnOfTicket(long ticketId, LocalDateTime now) {
        store.jdbc().update("""
                UPDATE return_requests SET status='COMPLETED',updated_at=? WHERE id=(
                  SELECT return_request_id FROM return_items WHERE id=(SELECT return_item_id FROM return_service_tickets WHERE id=?))
                """, now, ticketId);
    }
}
