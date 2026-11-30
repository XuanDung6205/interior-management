package org.example.eshop.commerce.payment;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.order.OrderCancellationService;
import org.example.eshop.commerce.order.OrderStore;
import org.example.eshop.commerce.port.OrderAuditPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;

/** Records a gateway collection from an order SePay has already returned. No network calls happen here. */
@Service
public class SePayGatewayCollection {
    public enum Result { CONFIRMED, PENDING, MISMATCH }

    private final OrderStore store;
    private final OrderAuditPort audit;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final OrderCancellationService cancellation;

    public SePayGatewayCollection(OrderStore store, OrderAuditPort audit, ObjectMapper mapper, Clock clock, OrderCancellationService cancellation) {
        this.cancellation = cancellation;
        this.store = store;
        this.audit = audit;
        this.mapper = mapper;
        this.clock = clock;
    }

    /**
     * Cancels an unconfirmed order whose only online payment passed its deadline. The caller must have just heard from
     * SePay that nothing was paid; money that still arrives later is recorded by {@link #record} with a pending refund.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean expire(long payment) {
        long orderId = store.jdbc().queryForObject("SELECT order_id FROM payments WHERE id=? AND provider=?", Long.class, payment, SePayGatewaySettings.PROVIDER);
        var owners = store.jdbc().query("SELECT user_id FROM orders WHERE id=?", (rs, n) -> (Long) rs.getObject(1), orderId);
        if (owners.isEmpty() || owners.get(0) == null) return false;
        store.jdbc().queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, owners.get(0));
        var order = store.find(orderId, true);
        if (!"PENDING_CONFIRMATION".equals(order.get("status")) || store.dispatched(orderId)
                || store.jdbc().queryForObject("SELECT COUNT(*) FROM orders WHERE id=? AND confirmed_at IS NOT NULL", Integer.class, orderId) > 0)
            return false;
        var coupon = store.jdbc().query("SELECT coupon_id FROM orders WHERE id=? AND coupon_id IS NOT NULL", (rs, n) -> rs.getLong(1), orderId);
        if (!coupon.isEmpty()) store.jdbc().queryForObject("SELECT id FROM coupons WHERE id=? FOR UPDATE", Long.class, coupon.get(0));
        var payments = store.rows("SELECT id,status,expires_at AS expiresAt FROM payments WHERE order_id=? ORDER BY id FOR UPDATE", orderId);
        // Only a single active attempt is covered by SePay's answer; anything else is left for staff.
        if (payments.size() != 1) return false;
        var only = payments.get(0);
        if (((Number) only.get("id")).longValue() != payment || !"PENDING".equals(only.get("status")) || only.get("expiresAt") == null
                || Instant.parse(only.get("expiresAt").toString()).isAfter(clock.instant()))
            return false;
        if (store.jdbc().queryForObject("SELECT COUNT(*) FROM refunds WHERE order_id=? AND status IN ('PENDING','SUCCEEDED')", Integer.class, orderId) > 0
                || store.jdbc().queryForObject("SELECT COUNT(*) FROM payment_events WHERE payment_id=?", Integer.class, payment) > 0)
            return false;
        cancellation.cancelExpiredLocked(orderId, "Đơn thanh toán online hết thời hạn; SePay Sandbox không ghi nhận giao dịch.");
        return true;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result record(long payment, SePayGatewayClient.GatewayOrder found) {
        if (!"CAPTURED".equals(found.status())) return Result.PENDING;
        long orderId = store.jdbc().queryForObject("SELECT order_id FROM payments WHERE id=? AND provider=?", Long.class, payment, SePayGatewaySettings.PROVIDER);
        // Same lock order as every other money writer: user, order, coupon, payment.
        var owners = store.jdbc().query("SELECT user_id FROM orders WHERE id=?", (rs, n) -> (Long) rs.getObject(1), orderId);
        if (!owners.isEmpty() && owners.get(0) != null) store.jdbc().queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, owners.get(0));
        var order = store.find(orderId, true);
        var coupon = store.jdbc().query("SELECT coupon_id FROM orders WHERE id=? AND coupon_id IS NOT NULL", (rs, n) -> rs.getLong(1), orderId);
        if (!coupon.isEmpty()) store.jdbc().queryForObject("SELECT id FROM coupons WHERE id=? FOR UPDATE", Long.class, coupon.get(0));
        var row = store.jdbc().queryForMap("SELECT status,amount,currency,provider_transaction_id FROM payments WHERE id=? FOR UPDATE", payment);
        var amount = (BigDecimal) row.get("amount");
        var paid = found.transactions().stream()
                .filter(t -> "PAYMENT".equals(t.type()) && "APPROVED".equals(t.status()) && "VND".equals(t.currency())
                        && t.amount().compareTo(amount) == 0 && t.id().matches("[A-Za-z0-9-]{1,100}"))
                .findFirst().orElse(null);
        boolean matches = paid != null && "VND".equals(row.get("currency")) && "VND".equals(found.currency())
                && found.amount().compareTo(amount) == 0
                && found.invoice().equals(SePayGatewayPayments.invoice(order.get("orderNumber").toString(), payment));
        if (!matches) return Result.MISMATCH;
        String reference = "PG-" + paid.id();
        if ("SUCCEEDED".equals(row.get("status")))
            return reference.equals(row.get("provider_transaction_id")) ? Result.CONFIRMED : Result.MISMATCH;
        boolean late = "CANCELLED".equals(order.get("status"));
        if (!(late ? Set.of("PENDING", "CANCELLED", "EXPIRED") : Set.of("PENDING")).contains(row.get("status"))) return Result.MISMATCH;
        BigDecimal total = new BigDecimal(order.get("grandTotal").toString());
        BigDecimal collected = store.jdbc().queryForObject("SELECT COALESCE(SUM(amount),0) FROM payments WHERE order_id=? AND status='SUCCEEDED'", BigDecimal.class, orderId);
        if (amount.compareTo(total.subtract(collected)) > 0) return Result.MISMATCH;
        if (store.jdbc().queryForObject("SELECT COUNT(*) FROM payments WHERE provider=? AND provider_transaction_id=?", Integer.class, SePayGatewaySettings.PROVIDER, reference) > 0)
            return Result.MISMATCH;
        var now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        // Only facts needed to reconcile are kept: no card number, payer account or holder name.
        store.insert("INSERT INTO payment_events(payment_id,provider,provider_event_id,event_type,payload,processing_status,received_at,processed_at) VALUES(?,?,?,'GATEWAY_PAYMENT',?,'PROCESSED',?,?)",
                payment, SePayGatewaySettings.PROVIDER, "pg:" + paid.id(),
                mapper.writeValueAsString(Map.of("invoice", found.invoice(), "amount", amount.toPlainString(), "method", paid.method(), "cardBrand", paid.cardBrand(), "reference", reference)), now, now);
        store.jdbc().update("UPDATE payments SET status='SUCCEEDED',provider_transaction_id=?,paid_at=?,updated_at=? WHERE id=?", reference, now, now, payment);
        store.jdbc().update("UPDATE orders SET confirmation_expires_at=NULL,expiry_retry_after=NULL WHERE id=?", orderId);
        if (late) {
            store.insert("INSERT INTO refunds(order_id,payment_id,provider,idempotency_key,amount,currency,status,reason,created_at,updated_at) VALUES(?,?,?,?,?,'VND','PENDING',?,?,?)",
                    orderId, payment, SePayGatewaySettings.PROVIDER, "cancel:" + payment, amount, "Cổng SePay Sandbox: khoản thu đến sau khi hủy đơn; chờ hoàn thủ công.", now, now);
        } else if (!coupon.isEmpty() && collected.add(amount).compareTo(total) >= 0) {
            int changed = store.jdbc().update("UPDATE coupon_redemptions SET status='APPLIED',redeemed_at=COALESCE(redeemed_at,?) WHERE order_id=? AND status IN ('RESERVED','APPLIED')", now, orderId);
            if (changed != 1) throw CommerceException.conflict("COUPON_RESERVATION_CHANGED", "Cần kiểm tra lượt ưu đãi của đơn.");
        }
        audit.appendSystem(orderId, "SEPAY_GATEWAY_CONFIRMED", Map.of("paymentId", payment, "status", row.get("status")),
                Map.of("paymentId", payment, "status", "SUCCEEDED", "amount", amount.toPlainString(), "lateCollection", late));
        return Result.CONFIRMED;
    }
}
