package org.example.eshop.commerce.payment;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.order.OrderCancellationService;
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

    private final SePayRepository sepay;
    private final PaymentRepository payments;
    private final OrderAuditPort audit;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final OrderCancellationService cancellation;

    public SePayGatewayCollection(SePayRepository sepay, PaymentRepository payments, OrderAuditPort audit, ObjectMapper mapper, Clock clock, OrderCancellationService cancellation) {
        this.cancellation = cancellation;
        this.sepay = sepay;
        this.payments = payments;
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
        long orderId = sepay.findOrderIdOfGatewayPayment(payment);
        var owner = payments.findOrderOwner(orderId);
        if (owner.isEmpty()) return false;
        payments.lockUser(owner.get());
        var order = payments.lockOrder(orderId);
        if (!"PENDING_CONFIRMATION".equals(order.get("status")) || payments.isDispatched(orderId) || sepay.isOrderConfirmed(orderId))
            return false;
        payments.findCouponId(orderId).ifPresent(payments::lockCoupon);
        var attempts = sepay.lockOrderPaymentDeadlines(orderId);
        // Only a single active attempt is covered by SePay's answer; anything else is left for staff.
        if (attempts.size() != 1) return false;
        var only = attempts.get(0);
        if (((Number) only.get("id")).longValue() != payment || !"PENDING".equals(only.get("status")) || only.get("expiresAt") == null
                || Instant.parse(only.get("expiresAt").toString()).isAfter(clock.instant()))
            return false;
        if (sepay.countActiveRefunds(orderId) > 0 || sepay.countEvents(payment) > 0)
            return false;
        cancellation.cancelExpiredLocked(orderId, "Đơn thanh toán online hết thời hạn; SePay Sandbox không ghi nhận giao dịch.");
        return true;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result record(long payment, SePayGatewayClient.GatewayOrder found) {
        if (!"CAPTURED".equals(found.status())) return Result.PENDING;
        long orderId = sepay.findOrderIdOfGatewayPayment(payment);
        // Same lock order as every other money writer: user, order, coupon, payment.
        payments.findOrderOwner(orderId).ifPresent(payments::lockUser);
        var order = payments.lockOrder(orderId);
        var coupon = payments.findCouponId(orderId);
        coupon.ifPresent(payments::lockCoupon);
        var row = sepay.lockPaymentMoney(payment);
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
        BigDecimal collected = payments.sumCollected(orderId);
        if (amount.compareTo(total.subtract(collected)) > 0) return Result.MISMATCH;
        if (sepay.countPaymentsWithReference(SePayGatewaySettings.PROVIDER, reference) > 0)
            return Result.MISMATCH;
        var now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        // Only facts needed to reconcile are kept: no card number, payer account or holder name.
        sepay.insertGatewayEvent(payment, "pg:" + paid.id(),
                mapper.writeValueAsString(Map.of("invoice", found.invoice(), "amount", amount.toPlainString(), "method", paid.method(), "cardBrand", paid.cardBrand(), "reference", reference)), now);
        sepay.markPaymentSucceeded(payment, reference, now);
        payments.clearOrderConfirmationDeadline(orderId);
        if (late) {
            sepay.insertLateCollectionRefund(orderId, payment, SePayGatewaySettings.PROVIDER, amount, "Cổng SePay Sandbox: khoản thu đến sau khi hủy đơn; chờ hoàn thủ công.", now);
        } else if (coupon.isPresent() && collected.add(amount).compareTo(total) >= 0) {
            int changed = payments.applyCouponRedemption(orderId, now);
            if (changed != 1) throw CommerceException.conflict("COUPON_RESERVATION_CHANGED", "Cần kiểm tra lượt ưu đãi của đơn.");
        }
        audit.appendSystem(orderId, "SEPAY_GATEWAY_CONFIRMED", Map.of("paymentId", payment, "status", row.get("status")),
                Map.of("paymentId", payment, "status", "SUCCEEDED", "amount", amount.toPlainString(), "lateCollection", late));
        return Result.CONFIRMED;
    }
}
