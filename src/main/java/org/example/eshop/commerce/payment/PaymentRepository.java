package org.example.eshop.commerce.payment;

import org.example.eshop.commerce.order.OrderStore;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * SQL for manual payments and refunds: payments, refunds, and the return requests a refund is based on.
 * <p>
 * Methods named lock* or taking {@code lock=true} use FOR UPDATE and must run inside the caller's
 * transaction; the services lock the order first. Rows are maps from {@link OrderStore#rows}, so money
 * is a two-decimal string and times are ISO-8601 UTC strings, as the API returns them.
 */
@Repository
public class PaymentRepository {
    public record RefundTotals(BigDecimal pending, BigDecimal refunded) {}

    private static final String PAYMENT_COLUMNS = "p.sepay_code AS sepayCode,p.sepay_bank AS sepayBank,p.sepay_account_number AS sepayAccountNumber,p.sepay_account_holder AS sepayAccountHolder,p.sepay_content AS sepayContent,p.id,p.order_id AS orderId,p.method,p.provider,p.status,p.amount,p.currency,p.provider_transaction_id AS reference,p.confirmation_note AS confirmationNote,p.verified_by AS verifierId,p.paid_at AS paidAt,p.expires_at AS expiresAt,p.created_at AS createdAt";
    private static final String REFUND_COLUMNS = "r.id,r.order_id AS orderId,r.payment_id AS paymentId,r.return_request_id AS returnRequestId,r.provider,r.status,r.amount,r.currency,r.reason,r.provider_refund_id AS reference,r.confirmation_note AS confirmationNote,r.resolution_note AS resolutionNote,r.processed_by AS processorId,r.completed_at AS completedAt,r.created_at AS createdAt,r.updated_at AS updatedAt,r.sepay_execution_state AS sepayExecutionState,r.sepay_request_key AS sepayRequestKey,r.sepay_refund_id AS sepayRefundId";

    private final OrderStore store;

    public PaymentRepository(OrderStore store) {
        this.store = store;
    }

    // ---- Orders and locks

    /** Order header owned by this user; throws 404 otherwise. */
    public Map<String,Object> findOwnedOrder(long orderId, long userId, boolean lock) { return store.owned(orderId, userId, lock); }

    /** Order header; throws 404 when missing. */
    public Map<String,Object> findOrder(long orderId) { return store.find(orderId, false); }

    /** Locks the order header; throws 404 when missing. */
    public Map<String,Object> lockOrder(long orderId) { return store.find(orderId, true); }

    /** True once any stock has left the warehouse for this order. */
    public boolean isDispatched(long orderId) { return store.dispatched(orderId); }

    /** The order's owner account; empty when the order is missing or has no owner. */
    public Optional<Long> findOrderOwner(long orderId) {
        var owners = store.jdbc().query("SELECT user_id FROM orders WHERE id=?", (rs, n) -> (Long) rs.getObject(1), orderId);
        return owners.isEmpty() ? Optional.empty() : Optional.ofNullable(owners.get(0));
    }

    /** Throws EmptyResultDataAccessException when the user does not exist. */
    public void lockUser(long userId) {
        store.jdbc().queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, userId);
    }

    public Optional<Long> findCouponId(long orderId) {
        return store.jdbc().query("SELECT coupon_id FROM orders WHERE id=? AND coupon_id IS NOT NULL", (rs, n) -> rs.getLong(1), orderId)
                .stream().findFirst();
    }

    public void lockCoupon(long couponId) {
        store.jdbc().queryForObject("SELECT id FROM coupons WHERE id=? FOR UPDATE", Long.class, couponId);
    }

    /** Online and bank payments are not auto-cancelled, so the COD confirmation deadline no longer applies. */
    public void clearOrderConfirmationDeadline(long orderId) {
        store.jdbc().update("UPDATE orders SET confirmation_expires_at=NULL,expiry_retry_after=NULL WHERE id=?", orderId);
    }

    /** Marks the coupon reservation as used. Returns rows changed (1 expected). */
    public int applyCouponRedemption(long orderId, LocalDateTime now) {
        return store.jdbc().update("UPDATE coupon_redemptions SET status='APPLIED',redeemed_at=COALESCE(redeemed_at,?) WHERE order_id=? AND status IN ('RESERVED','APPLIED')", now, orderId);
    }

    // ---- Payments

    public Optional<Long> findOrderIdOfPayment(long paymentId) {
        return store.jdbc().query("SELECT order_id FROM payments WHERE id=?", (rs, n) -> rs.getLong(1), paymentId).stream().findFirst();
    }

    /** Keys orderId, method, provider. */
    public List<Map<String,Object>> findPaymentsByKey(String idempotencyKey) {
        return store.rows("SELECT order_id AS orderId,method,provider FROM payments WHERE idempotency_key=?", idempotencyKey);
    }

    /** With lock, only payment rows are locked: joining the verifier would take user locks out of order. */
    public List<Map<String,Object>> findPayments(long orderId, boolean lock) {
        return store.rows("SELECT " + PAYMENT_COLUMNS + (lock ? "" : ",v.full_name AS verifierName") + " FROM payments p"
                + (lock ? "" : " LEFT JOIN users v ON v.id=p.verified_by") + " WHERE p.order_id=? ORDER BY p.id" + (lock ? " FOR UPDATE" : ""), orderId);
    }

    /** Payment columns used by refund screens, with SePay transaction details. */
    public List<Map<String,Object>> findRefundablePayments(long orderId, boolean lock) {
        return store.rows("SELECT id,method,provider,status,amount,currency,sepay_transaction_id AS sepayTransactionId,sepay_bank_account_id AS sepayBankAccountId FROM payments WHERE order_id=? ORDER BY id"
                + (lock ? " FOR UPDATE" : ""), orderId);
    }

    public BigDecimal sumCollected(long orderId) {
        return store.jdbc().queryForObject("SELECT COALESCE(SUM(amount),0) FROM payments WHERE order_id=? AND status='SUCCEEDED'", BigDecimal.class, orderId);
    }

    public RefundTotals refundTotals(long orderId) {
        var refunds = store.jdbc().queryForMap("SELECT COALESCE(SUM(CASE WHEN status='PENDING' THEN amount ELSE 0 END),0) AS pending,COALESCE(SUM(CASE WHEN status='SUCCEEDED' THEN amount ELSE 0 END),0) AS refunded FROM refunds WHERE order_id=?", orderId);
        return new RefundTotals((BigDecimal) refunds.get("pending"), (BigDecimal) refunds.get("refunded"));
    }

    /** PENDING COD or manual bank-transfer payment. */
    public void insertManualPayment(long orderId, String method, String provider, String key, BigDecimal amount, Object currency, LocalDateTime now) {
        store.insert("INSERT INTO payments(order_id,method,provider,idempotency_key,amount,currency,status,created_at,updated_at) VALUES(?,?,?,?,?,?,'PENDING',?,?)",
                orderId, method, provider, key, amount, currency, now, now);
    }

    /** Throws DataIntegrityViolationException when the reference is already used by another payment. */
    public void confirmPayment(long paymentId, String reference, String note, long verifiedBy, LocalDateTime now) {
        store.jdbc().update("UPDATE payments SET status='SUCCEEDED',provider_transaction_id=?,confirmation_note=?,verified_by=?,paid_at=?,updated_at=? WHERE id=?",
                reference, note, verifiedBy, now, now, paymentId);
    }

    /** Returns the new payment id. Caller owns the order transaction. */
    public long insertSePayPayment(long orderId, String key, BigDecimal amount, String bank, String account, String holder, LocalDateTime now) {
        return store.insert("INSERT INTO payments(order_id,method,provider,idempotency_key,amount,currency,status,sepay_bank,sepay_account_number,sepay_account_holder,created_at,updated_at) VALUES(?,'BANK_TRANSFER',?,?,?,'VND','PENDING',?,?,?,?,?)",
                orderId, SePaySettings.PROVIDER, key, amount, bank, account, holder, now, now);
    }

    public void assignSePayCode(long paymentId, String code, String content, LocalDateTime expiresAt, LocalDateTime nextCheckAt) {
        store.jdbc().update("UPDATE payments SET sepay_code=?,sepay_content=?,expires_at=?,sepay_next_check_at=? WHERE id=?", code, content, expiresAt, nextCheckAt, paymentId);
    }

    /** Returns the new payment id. Caller owns the order transaction. */
    public long insertGatewayPayment(long orderId, String key, BigDecimal amount, LocalDateTime expiresAt, LocalDateTime nextCheckAt, LocalDateTime now) {
        return store.insert("INSERT INTO payments(order_id,method,provider,idempotency_key,amount,currency,status,expires_at,sepay_next_check_at,created_at,updated_at) VALUES(?,'GATEWAY',?,?,?,'VND','PENDING',?,?,?,?)",
                orderId, SePayGatewaySettings.PROVIDER, key, amount, expiresAt, nextCheckAt, now, now);
    }

    /** Latest 25 SePay events of the order's payments. */
    public List<Map<String,Object>> findSePayEvents(long orderId) {
        return store.rows("SELECT e.id,e.provider_event_id AS providerEventId,e.payment_id AS paymentId,e.processing_status AS status,e.error_message AS reason,e.received_at AS receivedAt,JSON_UNQUOTE(JSON_EXTRACT(e.payload,'$.reference')) AS reference FROM payment_events e JOIN payments p ON p.id=e.payment_id WHERE p.order_id=? AND e.provider=? ORDER BY e.id DESC LIMIT 25",
                orderId, SePaySettings.PROVIDER);
    }

    /** Empty filters are ignored; query matches order number, customer or reference. */
    public long countStaffPayments(String status, String method, String query) {
        var args = new ArrayList<Object>();
        return store.jdbc().queryForObject("SELECT COUNT(*)" + PAYMENT_FROM + paymentWhere(status, method, query, args), Long.class, args.toArray());
    }

    public List<Map<String,Object>> findStaffPayments(String status, String method, String query, int size, long offset) {
        var args = new ArrayList<Object>();
        String where = paymentWhere(status, method, query, args);
        args.add(size);
        args.add(offset);
        return store.rows("SELECT " + PAYMENT_COLUMNS + ",v.full_name AS verifierName,o.grand_total AS grandTotal,o.order_number AS orderNumber,o.status AS orderStatus,u.id AS customerId,u.username,u.full_name AS fullName"
                + PAYMENT_FROM + " LEFT JOIN users v ON v.id=p.verified_by" + where + " ORDER BY p.created_at DESC,p.id DESC LIMIT ? OFFSET ?", args.toArray());
    }

    private static final String PAYMENT_FROM = " FROM payments p JOIN orders o ON o.id=p.order_id LEFT JOIN users u ON u.id=o.user_id";

    private static String paymentWhere(String status, String method, String query, List<Object> args) {
        String where = " WHERE 1=1";
        if (!status.isEmpty()) { where += " AND p.status=?"; args.add(status); }
        if (!method.isEmpty()) { where += " AND p.method=?"; args.add(method); }
        if (!query.isEmpty()) { where += " AND LOCATE(?,CONCAT_WS(' ',o.order_number,u.username,u.full_name,p.provider_transaction_id))>0"; args.add(query); }
        return where;
    }

    /** Gross successful payments per order, in one query for a page of orders. */
    public Map<Long,BigDecimal> sumCollectedByOrder(List<Long> orderIds) {
        var collected = new HashMap<Long,BigDecimal>();
        if (orderIds.isEmpty()) return collected;
        store.jdbc().query("SELECT order_id,SUM(amount) FROM payments WHERE status='SUCCEEDED' AND order_id IN (" + placeholders(orderIds) + ") GROUP BY order_id",
                rs -> { collected.put(rs.getLong(1), rs.getBigDecimal(2)); }, orderIds.toArray());
        return collected;
    }

    /** Pending and succeeded refunds per order, in one query for a page of orders. */
    public Map<Long,RefundTotals> refundTotalsByOrder(List<Long> orderIds) {
        var refunds = new HashMap<Long,RefundTotals>();
        if (orderIds.isEmpty()) return refunds;
        store.jdbc().query("SELECT order_id,SUM(CASE WHEN status='PENDING' THEN amount ELSE 0 END),SUM(CASE WHEN status='SUCCEEDED' THEN amount ELSE 0 END) FROM refunds WHERE order_id IN (" + placeholders(orderIds) + ") GROUP BY order_id",
                rs -> { refunds.put(rs.getLong(1), new RefundTotals(rs.getBigDecimal(2), rs.getBigDecimal(3))); }, orderIds.toArray());
        return refunds;
    }

    private static String placeholders(List<Long> ids) {
        return String.join(",", Collections.nCopies(ids.size(), "?"));
    }

    // ---- Refunds

    public Optional<Long> findOrderIdOfRefund(long refundId) {
        return store.jdbc().query("SELECT order_id FROM refunds WHERE id=?", (rs, n) -> rs.getLong(1), refundId).stream().findFirst();
    }

    /** Keys id, orderId, paymentId, returnRequestId, amount, reason. */
    public List<Map<String,Object>> findRefundsByKey(String idempotencyKey) {
        return store.rows("SELECT id,order_id AS orderId,payment_id AS paymentId,return_request_id AS returnRequestId,amount,reason FROM refunds WHERE idempotency_key=?", idempotencyKey);
    }

    /** With lock, only refund rows are locked: joining the processor would take user locks out of order. */
    public List<Map<String,Object>> findRefunds(long orderId, boolean lock) {
        return store.rows("SELECT " + REFUND_COLUMNS + (lock ? "" : ",u.full_name AS processorName") + " FROM refunds r"
                + (lock ? "" : " LEFT JOIN users u ON u.id=r.processed_by") + " WHERE r.order_id=? ORDER BY r.id" + (lock ? " FOR UPDATE" : ""), orderId);
    }

    /** The refund's return request id, or null when it is not based on a return. */
    public Long findReturnRequestIdOfRefund(long refundId) {
        var hint = store.rows("SELECT return_request_id AS returnRequestId FROM refunds WHERE id=?", refundId).get(0);
        return hint.get("returnRequestId") == null ? null : ((Number) hint.get("returnRequestId")).longValue();
    }

    /** Returns the new refund id. */
    public long insertManualRefund(long orderId, long paymentId, Long returnRequestId, Object provider, String key,
                                   BigDecimal amount, Object currency, String reason, LocalDateTime now) {
        return store.insert("INSERT INTO refunds(order_id,payment_id,return_request_id,provider,idempotency_key,amount,currency,status,reason,created_at,updated_at) VALUES(?,?,?,?,?,?,?,'PENDING',?,?,?)",
                orderId, paymentId, returnRequestId, provider, key, amount, currency, reason, now, now);
    }

    /** A payment collected after the order was cancelled is queued in full for refund. */
    public void insertLateCollectionRefund(long orderId, long paymentId, Object provider, BigDecimal amount, Object currency, LocalDateTime now) {
        store.insert("INSERT INTO refunds(order_id,payment_id,provider,idempotency_key,amount,currency,status,reason,created_at,updated_at) VALUES(?,?,?,?,?,?,'PENDING',?,?,?)",
                orderId, paymentId, provider, "cancel:" + paymentId, amount, currency, "Khoản thu đến sau khi hủy đơn; chờ đối soát hoàn tiền.", now, now);
    }

    /** Throws DuplicateKeyException when the reference is already used by another refund. */
    public void confirmRefund(long refundId, String reference, String note, long processedBy, LocalDateTime now) {
        store.jdbc().update("UPDATE refunds SET status='SUCCEEDED',provider_refund_id=?,confirmation_note=?,processed_by=?,completed_at=?,updated_at=? WHERE id=?",
                reference, note, processedBy, now, now, refundId);
    }

    public void cancelRefund(long refundId, String reason, long processedBy, LocalDateTime now) {
        store.jdbc().update("UPDATE refunds SET status='CANCELLED',resolution_note=?,processed_by=?,updated_at=? WHERE id=?", reason, processedBy, now, refundId);
    }

    /** Empty filters are ignored; query matches order number, customer or reference. */
    public long countStaffRefunds(String status, String query) {
        var args = new ArrayList<Object>();
        return store.jdbc().queryForObject("SELECT COUNT(*)" + REFUND_FROM + refundWhere(status, query, args), Long.class, args.toArray());
    }

    public List<Map<String,Object>> findStaffRefunds(String status, String query, int size, long offset) {
        var args = new ArrayList<Object>();
        String where = refundWhere(status, query, args);
        args.add(size);
        args.add(offset);
        return store.rows("SELECT " + REFUND_COLUMNS + ",v.full_name AS processorName,o.order_number AS orderNumber,o.status AS orderStatus,u.id AS customerId,u.username,u.full_name AS fullName,p.method AS paymentMethod,p.provider AS paymentProvider,p.status AS paymentStatus,p.sepay_transaction_id AS sepayTransactionId,p.sepay_bank_account_id AS sepayBankAccountId"
                + REFUND_FROM + " JOIN payments p ON p.id=r.payment_id LEFT JOIN users v ON v.id=r.processed_by" + where + " ORDER BY r.created_at DESC,r.id DESC LIMIT ? OFFSET ?", args.toArray());
    }

    private static final String REFUND_FROM = " FROM refunds r JOIN orders o ON o.id=r.order_id LEFT JOIN users u ON u.id=o.user_id";

    private static String refundWhere(String status, String query, List<Object> args) {
        String where = " WHERE 1=1";
        if (!status.isEmpty()) { where += " AND r.status=?"; args.add(status); }
        if (!query.isEmpty()) { where += " AND LOCATE(?,CONCAT_WS(' ',o.order_number,u.username,u.full_name,r.provider_refund_id))>0"; args.add(query); }
        return where;
    }

    // ---- Returns a refund is based on

    /** Locks the return request and its items; false when it does not belong to this order. */
    public boolean lockReturnRequest(long orderId, long returnRequestId) {
        var found = store.jdbc().queryForList("SELECT id FROM return_requests WHERE id=? AND order_id=? FOR UPDATE", Long.class, returnRequestId, orderId);
        if (found.isEmpty()) return false;
        store.jdbc().queryForList("SELECT id FROM return_items WHERE return_request_id=? ORDER BY id FOR UPDATE", Long.class, returnRequestId);
        return true;
    }

    /** Approved, received REFUND returns with the value of what came back; keys id, returnNumber, receivedValue, invalidLines. */
    public List<Map<String,Object>> findReturnCandidates(long orderId) {
        return store.rows("""
            SELECT rr.id,rr.return_number AS returnNumber,
              COALESCE(SUM(ri.received_quantity*oi.unit_price),0) AS receivedValue,
              COALESCE(SUM(CASE WHEN ri.received_quantity>oi.quantity THEN 1 ELSE 0 END),0) AS invalidLines
            FROM return_requests rr JOIN return_items ri ON ri.return_request_id=rr.id AND ri.order_id=rr.order_id
            JOIN order_items oi ON oi.id=ri.order_item_id AND oi.order_id=ri.order_id
            WHERE rr.order_id=? AND rr.status IN ('RECEIVED','COMPLETED') AND rr.resolution='REFUND'
              AND rr.approved_by IS NOT NULL
            GROUP BY rr.id,rr.return_number ORDER BY rr.id
            """, orderId);
    }

    /** Order items whose received returns add up to more than was ordered. */
    public int countOverclaimedItems(long orderId) {
        return store.jdbc().queryForObject("""
            SELECT COUNT(*) FROM (SELECT oi.id FROM return_items ri
              JOIN return_requests rr ON rr.id=ri.return_request_id AND rr.order_id=ri.order_id
              JOIN order_items oi ON oi.id=ri.order_item_id AND oi.order_id=ri.order_id
              WHERE rr.order_id=? AND rr.status IN ('RECEIVED','COMPLETED')
                AND rr.resolution='REFUND' AND rr.approved_by IS NOT NULL
              GROUP BY oi.id,oi.quantity HAVING SUM(ri.received_quantity)>oi.quantity) invalid_returns
            """, Integer.class, orderId);
    }
}
