package org.example.eshop.commerce.payment;

import org.example.eshop.commerce.order.OrderStore;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * SQL specific to SePay Sandbox: webhook/API transfer events, gateway checks, the reconciliation lease
 * on payments, and SePay refund execution. Locks shared with manual payments (user, order, coupon,
 * return) live in {@link PaymentRepository} so every money writer locks the same way.
 * <p>
 * Methods named lock* use FOR UPDATE and must run inside the caller's transaction.
 */
@Repository
public class SePayRepository {
    private static final String EVENT_VIEW = "e.id,e.payment_id AS paymentId,p.order_id AS orderId,e.provider_event_id AS providerEventId,e.processing_status AS status,e.error_message AS reason,e.received_at AS receivedAt,";
    private static final String EVENT_PAYLOAD = "JSON_UNQUOTE(JSON_EXTRACT(e.payload,'$.code')) AS code,JSON_UNQUOTE(JSON_EXTRACT(e.payload,'$.reference')) AS reference,JSON_UNQUOTE(JSON_EXTRACT(e.payload,'$.amount')) AS amount FROM payment_events e LEFT JOIN payments p ON p.id=e.payment_id";

    private final OrderStore store;

    public SePayRepository(OrderStore store) {
        this.store = store;
    }

    // ---- Transfer events (webhook and API)

    /** Keys id, orderId. */
    public List<Map<String,Object>> findPaymentsByCode(String code) {
        return store.rows("SELECT id,order_id AS orderId FROM payments WHERE provider=? AND sepay_code=?", SePaySettings.PROVIDER, code);
    }

    /** Inserts the event once; a retry of the same provider event id keeps the first row. */
    public void claimEvent(String providerEventId, String payload) {
        store.jdbc().update("INSERT INTO payment_events(provider,provider_event_id,event_type,payload) VALUES(?,?,'TRANSFER',?) ON DUPLICATE KEY UPDATE provider_event_id=VALUES(provider_event_id)",
                SePaySettings.PROVIDER, providerEventId, payload);
    }

    /** Raw columns id, payload, processing_status. */
    public Map<String,Object> lockEvent(String providerEventId) {
        return store.jdbc().queryForMap("SELECT id,payload,processing_status FROM payment_events WHERE provider=? AND provider_event_id=? FOR UPDATE",
                SePaySettings.PROVIDER, providerEventId);
    }

    /** Every raw payments column, locked. */
    public Map<String,Object> lockPaymentRow(long paymentId) {
        return store.jdbc().queryForMap("SELECT * FROM payments WHERE id=? FOR UPDATE", paymentId);
    }

    public void linkEventToPayment(long eventId, long paymentId) {
        store.jdbc().update("UPDATE payment_events SET payment_id=? WHERE id=?", paymentId, eventId);
    }

    /** Processed SePay events of the payment; keys eventId, payload. */
    public List<Map<String,Object>> findProcessedEvents(long paymentId) {
        return store.rows("SELECT provider_event_id AS eventId,payload FROM payment_events WHERE payment_id=? AND provider=? AND processing_status='PROCESSED'",
                paymentId, SePaySettings.PROVIDER);
    }

    public int countPaymentsWithReference(String provider, String reference) {
        return store.jdbc().queryForObject("SELECT COUNT(*) FROM payments WHERE provider=? AND provider_transaction_id=?", Integer.class, provider, reference);
    }

    public void markPaymentSucceeded(long paymentId, String reference, LocalDateTime now) {
        store.jdbc().update("UPDATE payments SET status='SUCCEEDED',provider_transaction_id=?,paid_at=?,updated_at=? WHERE id=?", reference, now, now, paymentId);
    }

    /** Keeps the first SePay transaction and bank account ids ever stored. */
    public void saveTransferIds(long paymentId, String transactionId, String bankAccountId) {
        store.jdbc().update("UPDATE payments SET sepay_transaction_id=COALESCE(sepay_transaction_id,?),sepay_bank_account_id=COALESCE(sepay_bank_account_id,?) WHERE id=?",
                transactionId, bankAccountId, paymentId);
    }

    /** Money that arrives after the order was cancelled is queued in full for a manual refund. */
    public void insertLateCollectionRefund(long orderId, long paymentId, String provider, BigDecimal amount, String reason, LocalDateTime now) {
        store.insert("INSERT INTO refunds(order_id,payment_id,provider,idempotency_key,amount,currency,status,reason,created_at,updated_at) VALUES(?,?,?,?,?,'VND','PENDING',?,?,?)",
                orderId, paymentId, provider, "cancel:" + paymentId, amount, reason, now, now);
    }

    public void finishEvent(long eventId, String status, String reason, LocalDateTime now) {
        store.jdbc().update("UPDATE payment_events SET processing_status=?,error_message=?,processed_at=? WHERE id=?", status, reason, now, eventId);
    }

    // ---- Staff review of failed events

    /** Keys id, status, reviewNote, reviewedBy, reviewedAt; empty when the event is not a SePay event. */
    public List<Map<String,Object>> lockEventForReview(long eventId) {
        return store.rows("SELECT id,processing_status AS status,review_note AS reviewNote,reviewed_by AS reviewedBy,reviewed_at AS reviewedAt FROM payment_events WHERE id=? AND provider=? FOR UPDATE",
                eventId, SePaySettings.PROVIDER);
    }

    public void markEventReviewed(long eventId, String note, long reviewedBy, LocalDateTime now) {
        store.jdbc().update("UPDATE payment_events SET review_note=?,reviewed_by=?,reviewed_at=? WHERE id=?", note, reviewedBy, now, eventId);
    }

    public Map<String,Object> findReviewedEvent(long eventId) {
        return store.rows("SELECT " + EVENT_VIEW + "'REVIEWED' AS reviewStatus,e.review_note AS reviewNote,e.reviewed_by AS reviewedBy,e.reviewed_at AS reviewedAt," + EVENT_PAYLOAD + " WHERE e.id=?", eventId).get(0);
    }

    /** 25 newest events with this processing status; reviewStatus is ALL, OPEN or REVIEWED. */
    public List<Map<String,Object>> findRecentEvents(String status, String reviewStatus, long offset) {
        String filter = "ALL".equals(reviewStatus) ? "" : " AND e.reviewed_at IS " + ("OPEN".equals(reviewStatus) ? "NULL" : "NOT NULL");
        return store.rows("SELECT " + EVENT_VIEW + "CASE WHEN e.reviewed_at IS NULL THEN 'OPEN' ELSE 'REVIEWED' END AS reviewStatus,e.review_note AS reviewNote,e.reviewed_at AS reviewedAt,e.reviewed_by AS reviewedBy,"
                + EVENT_PAYLOAD + " WHERE e.provider=? AND e.processing_status=?" + filter + " ORDER BY e.id DESC LIMIT 25 OFFSET ?",
                SePaySettings.PROVIDER, status, offset);
    }

    // ---- Gateway (card, QR, NAPAS QR) checks

    /** Keys status, orderNumber; empty when the payment is not a gateway payment. */
    public List<Map<String,Object>> findGatewayPayment(long paymentId) {
        return store.rows("SELECT p.status,o.order_number AS orderNumber FROM payments p JOIN orders o ON o.id=p.order_id WHERE p.id=? AND p.provider=?",
                paymentId, SePayGatewaySettings.PROVIDER);
    }

    public long findOrderIdOfGatewayPayment(long paymentId) {
        return store.jdbc().queryForObject("SELECT order_id FROM payments WHERE id=? AND provider=?", Long.class, paymentId, SePayGatewaySettings.PROVIDER);
    }

    public int findCheckAttempts(long paymentId) {
        return store.jdbc().queryForObject("SELECT sepay_check_attempts FROM payments WHERE id=?", Integer.class, paymentId);
    }

    public void recordGatewayCheck(long paymentId, String result, int attempts, LocalDateTime now, LocalDateTime nextCheckAt) {
        store.jdbc().update("UPDATE payments SET sepay_last_check_at=?,sepay_last_check_result=?,sepay_check_attempts=?,sepay_next_check_at=? WHERE id=?",
                now, result, attempts, nextCheckAt, paymentId);
    }

    /** Pending gateway payments that are due, plus ones of orders cancelled since lateSince (money may still arrive). */
    public List<Map<String,Object>> findDueGatewayPayments(LocalDateTime at, LocalDateTime lateSince, int limit) {
        return store.rows("SELECT p.id FROM payments p JOIN orders o ON o.id=p.order_id WHERE p.provider=? AND (p.sepay_next_check_at IS NULL OR p.sepay_next_check_at<=?) AND ((p.status='PENDING' AND o.status<>'CANCELLED') OR (o.status='CANCELLED' AND p.status IN ('PENDING','CANCELLED','EXPIRED') AND o.cancelled_at>=?)) ORDER BY COALESCE(p.sepay_next_check_at,p.created_at),p.id LIMIT ?",
                SePayGatewaySettings.PROVIDER, at, lateSince, limit);
    }

    public boolean isOrderConfirmed(long orderId) {
        return store.jdbc().queryForObject("SELECT COUNT(*) FROM orders WHERE id=? AND confirmed_at IS NOT NULL", Integer.class, orderId) > 0;
    }

    /** Keys id, status, expiresAt. */
    public List<Map<String,Object>> lockOrderPaymentDeadlines(long orderId) {
        return store.rows("SELECT id,status,expires_at AS expiresAt FROM payments WHERE order_id=? ORDER BY id FOR UPDATE", orderId);
    }

    public int countActiveRefunds(long orderId) {
        return store.jdbc().queryForObject("SELECT COUNT(*) FROM refunds WHERE order_id=? AND status IN ('PENDING','SUCCEEDED')", Integer.class, orderId);
    }

    public int countEvents(long paymentId) {
        return store.jdbc().queryForObject("SELECT COUNT(*) FROM payment_events WHERE payment_id=?", Integer.class, paymentId);
    }

    /** Raw columns status, amount, currency, provider_transaction_id. */
    public Map<String,Object> lockPaymentMoney(long paymentId) {
        return store.jdbc().queryForMap("SELECT status,amount,currency,provider_transaction_id FROM payments WHERE id=? FOR UPDATE", paymentId);
    }

    public void insertGatewayEvent(long paymentId, String providerEventId, String payload, LocalDateTime now) {
        store.insert("INSERT INTO payment_events(payment_id,provider,provider_event_id,event_type,payload,processing_status,received_at,processed_at) VALUES(?,?,?,'GATEWAY_PAYMENT',?,'PROCESSED',?,?)",
                paymentId, SePayGatewaySettings.PROVIDER, providerEventId, payload, now, now);
    }

    // ---- Bank-transfer reconciliation lease

    /** Raw columns pending, due, leased for pending SePay bank-transfer payments. */
    public Map<String,Object> findQueueStats(LocalDateTime now) {
        return store.jdbc().queryForMap("SELECT COUNT(*) AS pending,COALESCE(SUM(sepay_next_check_at IS NULL OR sepay_next_check_at<=?),0) AS due,COALESCE(SUM(sepay_lease_until>?),0) AS leased FROM payments WHERE provider=? AND status='PENDING'",
                now, now, SePaySettings.PROVIDER);
    }

    /** Due, unleased SePay payments: pending ones, late ones of recently cancelled orders, and paid ones missing SePay ids. */
    public List<Map<String,Object>> findDueTransferPayments(LocalDateTime at, LocalDateTime lateSince, int limit) {
        return store.rows("SELECT p.id FROM payments p JOIN orders o ON o.id=p.order_id WHERE p.provider=? AND (p.sepay_next_check_at IS NULL OR p.sepay_next_check_at<=?) AND (p.sepay_lease_until IS NULL OR p.sepay_lease_until<=?) AND ((p.status='PENDING' AND o.status<>'CANCELLED') OR (o.status='CANCELLED' AND p.status IN ('PENDING','CANCELLED','EXPIRED') AND o.cancelled_at>=?) OR (p.status='SUCCEEDED' AND (p.sepay_transaction_id IS NULL OR p.sepay_bank_account_id IS NULL))) ORDER BY COALESCE(p.sepay_next_check_at,p.created_at),p.id LIMIT ?",
                SePaySettings.PROVIDER, at, at, lateSince, limit);
    }

    /** Key code; empty when the payment is not a SePay bank-transfer payment. */
    public List<Map<String,Object>> findTransferCode(long paymentId) {
        return store.rows("SELECT sepay_code AS code FROM payments WHERE id=? AND provider=?", paymentId, SePaySettings.PROVIDER);
    }

    /** Takes the lease unless another worker holds an unexpired one. Returns rows changed (1 = claimed). */
    public int claimLease(long paymentId, String lease, LocalDateTime until, LocalDateTime at) {
        return store.jdbc().update("UPDATE payments SET sepay_lease_token=?,sepay_lease_until=? WHERE id=? AND provider=? AND (sepay_lease_until IS NULL OR sepay_lease_until<=?)",
                lease, until, paymentId, SePaySettings.PROVIDER, at);
    }

    /** Keys orderId, owner. */
    public List<Map<String,Object>> findOrderAndOwnerOfPayment(long paymentId) {
        return store.rows("SELECT p.order_id AS orderId,o.user_id AS owner FROM payments p JOIN orders o ON o.id=p.order_id WHERE p.id=?", paymentId);
    }

    public java.sql.Timestamp findConfirmedAt(long orderId) {
        return store.jdbc().queryForObject("SELECT confirmed_at FROM orders WHERE id=?", java.sql.Timestamp.class, orderId);
    }

    /** Keys id, provider, status, expiresAt, lease, leaseUntil. */
    public List<Map<String,Object>> lockOrderPaymentLeases(long orderId) {
        return store.rows("SELECT id,provider,status,expires_at AS expiresAt,sepay_lease_token AS lease,sepay_lease_until AS leaseUntil FROM payments WHERE order_id=? ORDER BY id FOR UPDATE", orderId);
    }

    public int countSettledEvents(long paymentId) {
        return store.jdbc().queryForObject("SELECT COUNT(*) FROM payment_events WHERE payment_id=? AND processing_status IN ('FAILED','PROCESSED')", Integer.class, paymentId);
    }

    /** Empty when this lease is no longer held. */
    public List<Integer> lockCheckAttempts(long paymentId, String lease) {
        return store.jdbc().queryForList("SELECT sepay_check_attempts FROM payments WHERE id=? AND sepay_lease_token=? FOR UPDATE", Integer.class, paymentId, lease);
    }

    public void releaseLease(long paymentId, String lease, String result, int attempts, LocalDateTime now, LocalDateTime nextCheckAt) {
        store.jdbc().update("UPDATE payments SET sepay_lease_token=NULL,sepay_lease_until=NULL,sepay_last_check_at=?,sepay_last_check_result=?,sepay_check_attempts=?,sepay_next_check_at=? WHERE id=? AND sepay_lease_token=?",
                now, result, attempts, nextCheckAt, paymentId, lease);
    }

    // ---- SePay refund execution

    /** At most 5 submitted refunds waiting for a provider answer; keys id, actor. */
    public List<Map<String,Object>> findDueRefundExecutions(LocalDateTime now) {
        return store.rows("SELECT id,sepay_requested_by AS actor FROM refunds WHERE provider=? AND status='PENDING' AND sepay_request_key IS NOT NULL AND sepay_execution_state IN ('UNKNOWN','PENDING') AND (sepay_retry_at IS NULL OR sepay_retry_at<=?) AND (sepay_lease_until IS NULL OR sepay_lease_until<=?) ORDER BY sepay_retry_at,id LIMIT 5",
                SePaySettings.PROVIDER, now, now);
    }

    /** Stores the staff-approved, immutable refund intent before any provider call. */
    public void startRefundExecution(long refundId, String requestKey, Object transactionId, Object bankAccountId, String originalReference, long requestedBy, LocalDateTime now) {
        store.jdbc().update("UPDATE refunds SET sepay_execution_state='UNKNOWN',sepay_request_key=?,sepay_transaction_id=?,sepay_bank_account_id=?,sepay_original_reference=?,sepay_requested_by=?,sepay_requested_at=?,sepay_retry_at=?,updated_at=? WHERE id=?",
                requestKey, transactionId, bankAccountId, originalReference, requestedBy, now, now, now, refundId);
    }

    /** Leases a submitted refund for 60 seconds; force ignores the retry time. Returns rows changed (1 = leased). */
    public int leaseRefund(long refundId, String lease, LocalDateTime until, LocalDateTime now, boolean force) {
        return store.jdbc().update("UPDATE refunds SET sepay_lease_token=?,sepay_lease_until=?,sepay_attempts=sepay_attempts+1 WHERE id=? AND status='PENDING' AND sepay_request_key IS NOT NULL AND (sepay_lease_until IS NULL OR sepay_lease_until<=?) AND (? OR sepay_retry_at IS NULL OR sepay_retry_at<=?)",
                lease, until, refundId, now, force, now);
    }

    /** Every raw refunds column. */
    public Map<String,Object> findRefundRow(long refundId) {
        return store.jdbc().queryForMap("SELECT * FROM refunds WHERE id=?", refundId);
    }

    public String findRefundLease(long refundId) {
        return store.jdbc().queryForObject("SELECT sepay_lease_token FROM refunds WHERE id=?", String.class, refundId);
    }

    /** Throws DuplicateKeyException when the provider refund id is already stored on another refund. */
    public void markRefundSucceeded(long refundId, String providerRefundId, long processedBy, LocalDateTime now) {
        store.jdbc().update("UPDATE refunds SET status='SUCCEEDED',provider_refund_id=?,processed_by=?,completed_at=?,sepay_refund_id=?,sepay_execution_state='SUCCEEDED',sepay_error_code=NULL,sepay_checked_at=?,sepay_retry_at=NULL,sepay_lease_token=NULL,sepay_lease_until=NULL,updated_at=? WHERE id=?",
                providerRefundId, processedBy, now, providerRefundId, now, now, refundId);
    }

    public void markRefundFailed(long refundId, long processedBy, String providerRefundId, String state, String error, LocalDateTime now) {
        store.jdbc().update("UPDATE refunds SET status='FAILED',processed_by=?,completed_at=?,sepay_refund_id=?,sepay_execution_state=?,sepay_error_code=?,sepay_checked_at=?,sepay_retry_at=NULL,sepay_lease_token=NULL,sepay_lease_until=NULL,updated_at=? WHERE id=?",
                processedBy, now, providerRefundId, state, error, now, now, refundId);
    }

    public void scheduleRefundRetry(long refundId, String state, String providerRefundId, String error, LocalDateTime now, LocalDateTime retryAt) {
        store.jdbc().update("UPDATE refunds SET sepay_execution_state=?,sepay_refund_id=?,sepay_error_code=?,sepay_checked_at=?,sepay_retry_at=?,sepay_lease_token=NULL,sepay_lease_until=NULL,updated_at=? WHERE id=?",
                state, providerRefundId, error, now, retryAt, now, refundId);
    }

    public String findPaymentReference(long paymentId) {
        return store.jdbc().queryForObject("SELECT provider_transaction_id FROM payments WHERE id=?", String.class, paymentId);
    }

    /** Payloads of processed SePay events of the payment; key payload. */
    public List<Map<String,Object>> findProcessedEventPayloads(long paymentId) {
        return store.rows("SELECT payload FROM payment_events WHERE payment_id=? AND provider=? AND processing_status='PROCESSED'", paymentId, SePaySettings.PROVIDER);
    }
}
