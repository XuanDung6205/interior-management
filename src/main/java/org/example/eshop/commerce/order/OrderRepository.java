package org.example.eshop.commerce.order;

import org.example.eshop.commerce.notification.OrderNotifications;
import org.example.eshop.commerce.port.CheckoutAddressPort.Address;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * SQL for the order aggregate: orders and their items, address, status history, and the coupon,
 * payment, refund and shipment rows that order lifecycle changes touch.
 * <p>
 * Methods named lock* use FOR UPDATE and must run inside the caller's transaction; the services
 * decide the lock order (users, order, coupon, payments, inventory). Rows come back as maps from
 * {@link OrderStore#rows}, so money is a two-decimal string and times are ISO-8601 UTC strings.
 */
@Repository
public class OrderRepository {
    /** userId is null when the order no longer has an owner account. */
    public record OwnerRow(Long userId) {}
    public record PlacedOrder(long id, String requestFingerprint) {}
    public record OrderEmailRecipient(String email, String fullName) {}

    private static final String SUMMARY_COLUMNS = """
            SELECT o.id,o.order_number AS orderNumber,o.status,o.currency,o.grand_total AS grandTotal,o.placed_at AS placedAt,
             (SELECT CAST(COALESCE(SUM(i.quantity),0) AS SIGNED) FROM order_items i WHERE i.order_id=o.id) AS itemCount,
             CASE WHEN o.grand_total=0 THEN 'NOT_REQUIRED'
                  WHEN (SELECT COALESCE(SUM(p.amount),0) FROM payments p WHERE p.order_id=o.id AND p.status='SUCCEEDED')>=o.grand_total THEN 'SUCCEEDED'
                  WHEN EXISTS(SELECT 1 FROM payments p WHERE p.order_id=o.id AND p.status='SUCCEEDED') THEN 'PARTIALLY_PAID'
                  WHEN o.status='CANCELLED' THEN 'CANCELLED' ELSE 'PENDING' END AS paymentStatus,
             CASE WHEN EXISTS(SELECT 1 FROM shipments s WHERE s.order_id=o.id AND s.status='IN_TRANSIT') THEN 'IN_TRANSIT'
                  WHEN EXISTS(SELECT 1 FROM shipments s WHERE s.order_id=o.id AND s.status='DELIVERED') THEN 'DELIVERED'
                  WHEN EXISTS(SELECT 1 FROM shipments s WHERE s.order_id=o.id AND s.status IN ('FAILED','RETURNED')) THEN 'EXCEPTION'
                  WHEN EXISTS(SELECT 1 FROM shipments s WHERE s.order_id=o.id AND s.status<>'CANCELLED') THEN 'PENDING'
                  ELSE 'NOT_CREATED' END AS shipmentStatus""";

    private final OrderStore store;

    public OrderRepository(OrderStore store) {
        this.store = store;
    }

    // ---- Locks shared by every order writer

    /** Locks the user row. Throws EmptyResultDataAccessException when the user does not exist. */
    public void lockUser(long userId) {
        store.jdbc().queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, userId);
    }

    public void lockCoupon(long couponId) {
        store.jdbc().queryForObject("SELECT id FROM coupons WHERE id=? FOR UPDATE", Long.class, couponId);
    }

    // ---- Order header

    /** Order header owned by this user; throws 404 otherwise. */
    public Map<String,Object> findOwned(long id, long userId, boolean lock) { return store.owned(id, userId, lock); }

    /** Order header; throws 404 when missing. */
    public Map<String,Object> find(long id, boolean lock) { return store.find(id, lock); }

    /** True once any stock has left the warehouse for this order. */
    public boolean isDispatched(long id) { return store.dispatched(id); }

    public Optional<OwnerRow> findOwner(long orderId) {
        return store.jdbc().query("SELECT user_id FROM orders WHERE id=?", (rs, n) -> new OwnerRow((Long) rs.getObject(1)), orderId)
                .stream().findFirst();
    }

    /** Owner re-read after locking; the order must exist. */
    public Long currentOwnerId(long orderId) {
        return store.jdbc().queryForObject("SELECT user_id FROM orders WHERE id=?", Long.class, orderId);
    }

    public Optional<Long> findCouponId(long orderId) {
        return store.jdbc().query("SELECT coupon_id FROM orders WHERE id=? AND coupon_id IS NOT NULL", (rs, n) -> rs.getLong(1), orderId)
                .stream().findFirst();
    }

    public int countHistory(long orderId, String fromStatus, String toStatus) {
        return store.jdbc().queryForObject("SELECT COUNT(*) FROM order_status_history WHERE order_id=? AND from_status=? AND to_status=?",
                Integer.class, orderId, fromStatus, toStatus);
    }

    /** Sets the status and stamps confirmed_at / completed_at the first time those states are reached. */
    public void updateStatus(long id, String toStatus, LocalDateTime now) {
        store.jdbc().update("UPDATE orders SET status=?,confirmed_at=CASE WHEN ?='CONFIRMED' THEN COALESCE(confirmed_at,?) ELSE confirmed_at END,completed_at=CASE WHEN ?='COMPLETED' THEN COALESCE(completed_at,?) ELSE completed_at END,updated_at=? WHERE id=?",
                toStatus, toStatus, now, toStatus, now, now, id);
    }

    public void clearConfirmationDeadline(long id) {
        store.jdbc().update("UPDATE orders SET confirmation_expires_at=NULL,expiry_retry_after=NULL WHERE id=?", id);
    }

    public void setConfirmationDeadline(long id, LocalDateTime deadline) {
        store.jdbc().update("UPDATE orders SET confirmation_expires_at=? WHERE id=?", deadline, id);
    }

    public void markCancelled(long id, String reason, LocalDateTime now) {
        store.jdbc().update("UPDATE orders SET status='CANCELLED',cancelled_at=?,cancel_reason=?,updated_at=? WHERE id=?", now, reason, now, id);
    }

    public String findInternalNote(long id) {
        return store.jdbc().queryForObject("SELECT internal_note FROM orders WHERE id=?", String.class, id);
    }

    public void updateInternalNote(long id, String note, LocalDateTime now) {
        store.jdbc().update("UPDATE orders SET internal_note=?,updated_at=? WHERE id=?", note, now, id);
    }

    /** changedBy is null for system changes such as automatic expiry. */
    public void insertHistory(long orderId, String fromStatus, String toStatus, Long changedBy, String note, LocalDateTime at) {
        store.insert("INSERT INTO order_status_history(order_id,from_status,to_status,changed_by,note,changed_at) VALUES(?,?,?,?,?,?)",
                orderId, fromStatus, toStatus, changedBy, note, at);
    }

    // ---- Checkout

    public Optional<PlacedOrder> findByIdempotencyKey(long userId, String scopedKey) {
        return store.jdbc().query("SELECT id,request_fingerprint FROM orders WHERE user_id=? AND idempotency_key=?",
                (rs, n) -> new PlacedOrder(rs.getLong(1), java.util.Objects.toString(rs.getString(2), "")), userId, scopedKey)
                .stream().findFirst();
    }

    public Optional<OrderEmailRecipient> findOrderEmailRecipient(long userId) {
        return store.jdbc().query("SELECT email,COALESCE(full_name,username) FROM users WHERE id=?",
                (rs, n) -> new OrderEmailRecipient(rs.getString(1), rs.getString(2)), userId).stream().findFirst();
    }

    /** Locks the user's ACTIVE cart; false when it is not theirs or no longer active. */
    public boolean lockActiveCart(long cartId, long userId) {
        return !store.jdbc().query("SELECT id FROM carts WHERE id=? AND user_id=? AND status='ACTIVE' FOR UPDATE",
                (rs, n) -> rs.getLong(1), cartId, userId).isEmpty();
    }

    /** Returns the new order id. Amounts are the quote's two-decimal strings. */
    public long insertOrder(String number, long userId, String scopedKey, String requestHash, CheckoutQuote q,
                            Long couponId, String customerNote, LocalDateTime now) {
        return store.insert("""
            INSERT INTO orders(order_number,user_id,idempotency_key,request_fingerprint,status,currency,subtotal,discount_amount,shipping_fee,assembly_fee,tax_amount,grand_total,coupon_id,coupon_code_snapshot,customer_note,placed_at,updated_at,assembly_requested)
            VALUES(?,?,?,?,'PENDING_CONFIRMATION','VND',?,?,?,?,?,?,?,?,?,?,?,?)
            """, number, userId, scopedKey, requestHash, q.subtotal(), q.discountAmount(), q.shippingFee(), q.assemblyFee(),
                q.taxAmount(), q.grandTotal(), couponId, q.couponCode(), customerNote, now, now, q.assemblyRequested());
    }

    /** Snapshot of the line as priced at checkout. Returns the new order item id. */
    public long insertItem(long orderId, CheckoutQuote.Line line) {
        return store.insert("""
            INSERT INTO order_items(order_id,product_id,variant_id,product_name,variant_name,sku,image_url,color_name,dimensions_snapshot,materials_snapshot,warranty_months,assembly_required,quantity,unit_price,discount_amount)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,0)
            """, orderId, line.productId(), line.variantId(), line.productName(), line.variantName(), line.sku(), line.imageUrl(),
                line.colorName(), line.dimensionsSnapshot(), line.materialsSnapshot(), line.warrantyMonths(), line.assemblyRequired(),
                line.quantity(), line.unitPrice());
    }

    public void insertShippingAddress(long orderId, Address a) {
        store.insert("""
            INSERT INTO order_addresses(order_id,address_type,recipient_name,phone,email,address_line1,address_line2,ward_name,district_name,province_name,postal_code,country_code,company_name,tax_code)
            VALUES(?,'SHIPPING',?,?,?,?,?,?,?,?,?,?,?,?)
            """, orderId, a.recipientName(), a.phone(), a.email(), a.addressLine1(), a.addressLine2(), a.wardName(),
                a.districtName(), a.provinceName(), a.postalCode(), a.countryCode(), a.companyName(), a.taxCode());
    }

    public void insertPlacedHistory(long orderId, long userId, LocalDateTime now) {
        store.insert("INSERT INTO order_status_history(order_id,from_status,to_status,changed_by,note,changed_at) VALUES(?,NULL,'PENDING_CONFIRMATION',?,'Khách hàng đặt đơn',?)",
                orderId, userId, now);
    }

    public void insertCouponReservation(long couponId, long orderId, long userId, String discountAmount, LocalDateTime now) {
        store.insert("INSERT INTO coupon_redemptions(coupon_id,order_id,user_id,discount_amount,status,expires_at,created_at) VALUES(?,?,?,?,'RESERVED',NULL,?)",
                couponId, orderId, userId, discountAmount, now);
    }

    /** PENDING COD or manual bank-transfer payment for the whole order. */
    public void insertPendingPayment(long orderId, String method, String provider, String key, String amount, LocalDateTime now) {
        store.insert("INSERT INTO payments(order_id,method,provider,idempotency_key,amount,currency,status,created_at,updated_at) VALUES(?,?,?, ?,?,'VND','PENDING',?,?)",
                orderId, method, provider, key, amount, now, now);
    }

    /** Returns rows changed: 1 when the cart was still ACTIVE. */
    public int convertCart(long cartId, long userId, LocalDateTime now) {
        return store.jdbc().update("UPDATE carts SET status='CONVERTED',updated_at=? WHERE id=? AND user_id=? AND status='ACTIVE'", now, cartId, userId);
    }

    public void queuePlacedNotification(Clock clock, long orderId) {
        OrderNotifications.placed(store.jdbc(), clock, orderId);
    }

    // ---- Coupon, payment, refund and shipment rows changed with the order

    /** Marks the reservation as used. Returns rows changed (1 expected). */
    public int applyCouponRedemption(long orderId, LocalDateTime now) {
        return store.jdbc().update("UPDATE coupon_redemptions SET status='APPLIED',redeemed_at=COALESCE(redeemed_at,?) WHERE order_id=? AND status IN ('RESERVED','APPLIED')", now, orderId);
    }

    public void releaseCouponRedemptions(long orderId) {
        store.jdbc().update("UPDATE coupon_redemptions SET status='RELEASED',expires_at=NULL WHERE order_id=? AND status IN ('RESERVED','APPLIED')", orderId);
    }

    /** Locks the order's payments; keys id, status, amount, currency, provider. */
    public List<Map<String,Object>> lockPayments(long orderId) {
        return store.rows("SELECT id,status,amount,currency,provider FROM payments WHERE order_id=? ORDER BY id FOR UPDATE", orderId);
    }

    /** Locks the order's payments; keys method, provider, status. */
    public List<Map<String,Object>> lockPaymentKinds(long orderId) {
        return store.rows("SELECT method,provider,status FROM payments WHERE order_id=? ORDER BY id FOR UPDATE", orderId);
    }

    /** Sets every still-PENDING payment of the order to the given status. */
    public void closePendingPayments(long orderId, String status, LocalDateTime now) {
        store.jdbc().update("UPDATE payments SET status=?,updated_at=? WHERE order_id=? AND status='PENDING'", status, now, orderId);
    }

    /** A confirmed order is no longer auto-cancelled, so its unpaid payment with this provider stays payable. */
    public void removePaymentExpiry(long orderId, String provider, LocalDateTime now) {
        store.jdbc().update("UPDATE payments SET expires_at=NULL,updated_at=? WHERE order_id=? AND provider=? AND status='PENDING'", now, orderId, provider);
    }

    /** Refunds of this payment that are pending or done. */
    public BigDecimal heldRefundAmount(long paymentId) {
        return store.jdbc().queryForObject("SELECT COALESCE(SUM(amount),0) FROM refunds WHERE payment_id=? AND status IN ('PENDING','SUCCEEDED')", BigDecimal.class, paymentId);
    }

    public int countActiveRefunds(long orderId) {
        return store.jdbc().queryForObject("SELECT COUNT(*) FROM refunds WHERE order_id=? AND status IN ('PENDING','SUCCEEDED')", Integer.class, orderId);
    }

    public void insertCancellationRefund(long orderId, long paymentId, Object provider, BigDecimal amount, Object currency,
                                         String reason, LocalDateTime now) {
        store.insert("INSERT INTO refunds(order_id,payment_id,provider,idempotency_key,amount,currency,status,reason,created_at,updated_at) VALUES(?,?,?, ?,?,?,'PENDING',?,?,?)",
                orderId, paymentId, provider, "cancel:" + paymentId, amount, currency, reason, now, now);
    }

    /** Cancels shipments that have not left yet, and their pending installation jobs. */
    public void cancelOpenShipments(long orderId) {
        store.jdbc().update("UPDATE shipments SET status='CANCELLED',installation_status=CASE WHEN installation_required=1 AND installation_status IN ('PENDING','SCHEDULED') THEN 'CANCELLED' ELSE installation_status END WHERE order_id=? AND status IN ('PENDING','READY')", orderId);
    }

    // ---- Lifecycle readiness

    public int countItems(long orderId) {
        return store.jdbc().queryForObject("SELECT COUNT(*) FROM order_items WHERE order_id=?", Integer.class, orderId);
    }

    /** Items whose quantity is not fully held in stock (held = reserved - released). */
    public int countItemsWithoutFullHold(long orderId) {
        return store.jdbc().queryForObject("SELECT COUNT(*) FROM order_items i WHERE i.order_id=? AND i.quantity<>(SELECT COALESCE(SUM(r.quantity-r.released_quantity),0) FROM inventory_reservations r WHERE r.order_item_id=i.id)",
                Integer.class, orderId);
    }

    // ---- COD confirmation expiry

    /** Raw column values: status, grand_total, confirmed_at, confirmation_expires_at, expiry_retry_after. */
    public Map<String,Object> findExpiryHeader(long orderId) {
        return store.jdbc().queryForMap("SELECT status,grand_total,confirmed_at,confirmation_expires_at,expiry_retry_after FROM orders WHERE id=?", orderId);
    }

    /** Empty unless the order is still waiting for confirmation with a deadline. */
    public List<Integer> findExpiryAttempts(long orderId) {
        return store.jdbc().queryForList("SELECT expiry_attempts FROM orders WHERE id=? AND status='PENDING_CONFIRMATION' AND confirmation_expires_at IS NOT NULL", Integer.class, orderId);
    }

    public void scheduleExpiryRetry(long orderId, int attempts, LocalDateTime retryAfter) {
        store.jdbc().update("UPDATE orders SET expiry_attempts=?,expiry_retry_after=? WHERE id=?", attempts, retryAfter, orderId);
    }

    /** Up to 100 unpaid COD orders whose confirmation deadline has passed, oldest deadline first. */
    public List<Long> findExpiredCodOrderIds(LocalDateTime now) {
        return store.jdbc().queryForList("""
            SELECT o.id FROM orders o WHERE o.status='PENDING_CONFIRMATION' AND o.grand_total>0
              AND o.confirmation_expires_at IS NOT NULL AND o.confirmation_expires_at<=?
              AND (o.expiry_retry_after IS NULL OR o.expiry_retry_after<=?)
              AND NOT EXISTS(SELECT 1 FROM payments p WHERE p.order_id=o.id AND (p.method<>'COD' OR p.provider<>'COD' OR p.status='SUCCEEDED'))
            ORDER BY o.confirmation_expires_at,o.id LIMIT 100
            """, Long.class, now, now);
    }

    // ---- Customer order list and detail

    /** status empty means every status. */
    public long countCustomerOrders(long userId, String status) {
        return store.jdbc().queryForObject("SELECT COUNT(*) FROM orders o" + customerFilter(status), Long.class, customerParameters(userId, status).toArray());
    }

    public List<Map<String,Object>> findCustomerOrders(long userId, String status, int size, long offset) {
        var parameters = customerParameters(userId, status);
        parameters.add(size);
        parameters.add(offset);
        return store.rows(SUMMARY_COLUMNS + "\nFROM orders o\n" + customerFilter(status) + " ORDER BY o.placed_at DESC,o.id DESC LIMIT ? OFFSET ?", parameters.toArray());
    }

    private static String customerFilter(String status) {
        return " WHERE o.user_id=?" + (status.isEmpty() ? "" : " AND o.status=?");
    }

    private static List<Object> customerParameters(long userId, String status) {
        var parameters = new java.util.ArrayList<Object>();
        parameters.add(userId);
        if (!status.isEmpty()) parameters.add(status);
        return parameters;
    }

    public List<Map<String,Object>> findItems(long orderId) {
        return store.rows("""
            SELECT id,variant_id AS variantId,product_id AS productId,sku,product_name AS productName,variant_name AS variantName,
             image_url AS imageUrl,color_name AS colorName,dimensions_snapshot AS dimensionsSnapshot,materials_snapshot AS materialsSnapshot,
             warranty_months AS warrantyMonths,assembly_required AS assemblyRequired,quantity,unit_price AS unitPrice,discount_amount AS discountAmount,line_total AS lineTotal
            FROM order_items WHERE order_id=? ORDER BY id
            """, orderId);
    }

    public Optional<Map<String,Object>> findShippingAddress(long orderId) {
        return store.rows("""
            SELECT recipient_name AS recipientName,phone,email,address_line1 AS addressLine1,address_line2 AS addressLine2,
             ward_name AS wardName,district_name AS districtName,province_name AS provinceName,postal_code AS postalCode,
             country_code AS countryCode,company_name AS companyName,tax_code AS taxCode FROM order_addresses WHERE order_id=? AND address_type='SHIPPING'
            """, orderId).stream().findFirst();
    }

    public List<Map<String,Object>> findPayments(long orderId) {
        return store.rows("SELECT id,method,status,amount,currency,paid_at AS paidAt FROM payments WHERE order_id=? ORDER BY id", orderId);
    }

    public List<Map<String,Object>> findShipments(long orderId) {
        return store.rows("""
            SELECT id,status,tracking_number AS trackingNumber,carrier,
              shipped_at AS shippedAt,delivered_at AS deliveredAt,
              scheduled_from AS scheduledFrom,scheduled_to AS scheduledTo,
              installation_required AS installationRequired,installation_status AS installationStatus,
              installation_scheduled_at AS installationScheduledAt,
              installation_completed_at AS installationCompletedAt
            FROM shipments WHERE order_id=? ORDER BY id
            """, orderId);
    }

    /** Shipment status changes, read from the audit log. */
    public List<Map<String,Object>> findShipmentEvents(long orderId) {
        return store.rows("""
            SELECT s.id AS shipmentId,
              JSON_UNQUOTE(JSON_EXTRACT(a.before_data,'$.status')) AS fromStatus,
              JSON_UNQUOTE(JSON_EXTRACT(a.after_data,'$.status')) AS toStatus,
              JSON_UNQUOTE(JSON_EXTRACT(a.after_data,'$.reason')) AS reason,
              a.created_at AS changedAt
            FROM audit_logs a JOIN shipments s ON a.entity_id=CAST(s.id AS CHAR)
            WHERE a.entity_type='SHIPMENT' AND a.action='SHIPMENT_STATUS' AND s.order_id=?
            ORDER BY a.created_at,a.id
            """, orderId);
    }

    public List<Map<String,Object>> findHistory(long orderId) {
        return store.rows("SELECT from_status AS fromStatus,to_status AS toStatus,note,changed_at AS changedAt FROM order_status_history WHERE order_id=? ORDER BY changed_at,id", orderId);
    }

    public List<Map<String,Object>> findRefunds(long orderId) {
        return store.rows("SELECT id,payment_id AS paymentId,status,amount,currency,reason FROM refunds WHERE order_id=? ORDER BY id", orderId);
    }

    // ---- Staff order list, detail and CSV export

    public long countAdminOrders(AdminOrderSearch.Filter filter) {
        return store.jdbc().queryForObject("SELECT COUNT(*)" + AdminOrderSearch.FROM + filter.where(), Long.class, filter.parameters().toArray());
    }

    /** Customer columns come back flat (customerId, customerUsername, ...); the service nests them. */
    public List<Map<String,Object>> findAdminOrders(AdminOrderSearch.Filter filter, int size, long offset) {
        var parameters = new java.util.ArrayList<Object>(filter.parameters());
        parameters.add(size);
        parameters.add(offset);
        return store.rows(SUMMARY_COLUMNS + """
            ,
             u.id AS customerId,u.username AS customerUsername,u.full_name AS customerFullName,u.email AS customerEmail,
             a.recipient_name AS recipientName,a.phone AS recipientPhone
            """ + AdminOrderSearch.FROM + filter.where() + " ORDER BY o.placed_at DESC,o.id DESC LIMIT ? OFFSET ?", parameters.toArray());
    }

    public Map<String,Object> findAdminMeta(long orderId) {
        return store.rows("""
            SELECT o.internal_note AS internalNote,o.confirmed_at AS confirmedAt,o.completed_at AS completedAt,o.updated_at AS updatedAt,
              u.id AS customerId,u.username AS customerUsername,u.full_name AS customerFullName,u.email AS customerEmail
            FROM orders o LEFT JOIN users u ON u.id=o.user_id WHERE o.id=?
            """, orderId).get(0);
    }

    /** At most limit rows, newest first, with collected and refunded totals. */
    public List<Map<String,Object>> findForExport(AdminOrderSearch.Filter filter, int limit) {
        var parameters = new java.util.ArrayList<Object>(filter.parameters());
        parameters.add(limit);
        return store.rows("""
            SELECT o.order_number AS orderNumber,o.placed_at AS placedAt,o.status,a.recipient_name AS recipientName,a.phone AS recipientPhone,
              o.subtotal,o.discount_amount AS discountAmount,o.shipping_fee AS shippingFee,o.assembly_fee AS assemblyFee,
              o.tax_amount AS taxAmount,o.grand_total AS grandTotal,o.currency,
              (SELECT COALESCE(SUM(p.amount),0) FROM payments p WHERE p.order_id=o.id AND p.status='SUCCEEDED') AS collectedAmount,
              (SELECT COALESCE(SUM(r.amount),0) FROM refunds r WHERE r.order_id=o.id AND r.status='SUCCEEDED') AS refundedAmount
            """ + AdminOrderSearch.FROM + filter.where() + " ORDER BY o.placed_at DESC,o.id DESC LIMIT ?", parameters.toArray());
    }
}
