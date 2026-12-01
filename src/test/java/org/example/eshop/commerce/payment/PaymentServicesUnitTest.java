package org.example.eshop.commerce.payment;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.order.*;
import org.example.eshop.commerce.port.OrderAuditPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Money rules of manual payments and refunds, with the database replaced by a mocked PaymentRepository. */
class PaymentServicesUnitTest {
    private static final long STAFF = 7L, CUSTOMER = 42L, ORDER = 100L, PAYMENT = 5L;
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC);
    private PaymentRepository payments;

    @BeforeEach void setUp() {
        payments = mock(PaymentRepository.class);
    }

    private static Map<String,Object> row(Object... pairs) {
        var map = new HashMap<String,Object>();
        for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], pairs[i + 1]);
        return map;
    }

    @Test void paymentKeyReusedForAnotherOrderIsAConflict() {
        var actors = mock(CheckoutQuoteService.class);
        when(actors.actorId()).thenReturn(CUSTOMER);
        when(actors.hash(any())).thenReturn("hash");
        var rules = mock(PaymentMethodRules.class);
        when(rules.allowsNew("COD")).thenReturn(true);
        when(payments.findOwnedOrder(ORDER, CUSTOMER, true)).thenReturn(row("id", ORDER, "status", "PENDING_CONFIRMATION"));
        when(payments.findPaymentsByKey("manual:hash")).thenReturn(List.of(row("orderId", 999L, "method", "COD", "provider", "COD")));
        var service = new PaymentService(payments, mock(PaymentQueryService.class), actors, mock(OrderAdminAccess.class),
                mock(BankTransferSettings.class), mock(OrderAuditPort.class), mock(OrderCompletionPolicy.class),
                mock(OrderLifecycleService.class), clock, mock(SePayPayments.class));
        service.paymentOptions(rules, mock(SePayGatewayPayments.class));

        var error = assertThrows(CommerceException.class, () -> service.create(ORDER, "COD", "key-12345"));
        assertEquals("IDEMPOTENCY_CONFLICT", error.getCode());
        verify(payments, never()).insertManualPayment(anyLong(), any(), any(), any(), any(), any(), any());
    }

    @Test void refundCannotExceedWhatThePaymentStillHasLeft() {
        var access = mock(OrderAdminAccess.class);
        when(access.requireStaff()).thenReturn(STAFF);
        when(access.lock(ORDER, STAFF)).thenReturn(row("id", ORDER, "status", "CANCELLED"));
        var hashes = mock(CheckoutQuoteService.class);
        when(hashes.hash(any())).thenReturn("hash");
        when(payments.findRefundsByKey(any())).thenReturn(List.of());
        var queries = mock(RefundQueryService.class);
        when(queries.payments(ORDER, true)).thenReturn(List.of(row("id", PAYMENT, "status", "SUCCEEDED", "method", "COD", "provider", "COD", "amount", "1000000.00", "currency", "VND")));
        when(queries.refunds(ORDER, true)).thenReturn(List.of(row("id", 1L, "paymentId", PAYMENT, "status", "SUCCEEDED", "amount", "800000.00")));
        var service = new RefundService(payments, access, queries, new RefundPolicy(payments), hashes, mock(OrderAuditPort.class), clock);

        var error = assertThrows(CommerceException.class, () -> service.create(ORDER, PAYMENT, "300000.00", "Hoàn tiền", null, "key-12345"));
        assertEquals("REFUND_EXCEEDS_BALANCE", error.getCode());
        verify(payments, never()).insertManualRefund(anyLong(), anyLong(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test void returnsThatClaimMoreThanWasOrderedAreNotRefundable() {
        when(payments.findReturnCandidates(ORDER)).thenReturn(List.of(row("id", 9L, "returnNumber", "RT-9", "receivedValue", "500000.00", "invalidLines", 0)));
        when(payments.countOverclaimedItems(ORDER)).thenReturn(1);
        var order = row("id", ORDER, "subtotal", "1000000.00", "discountAmount", "0.00", "grandTotal", "1000000.00");

        assertEquals(List.of(), new RefundPolicy(payments).eligibleReturns(order, List.of()));
        verify(payments, never()).sumCollected(anyLong());
    }

    @Test void returnRefundIsCappedByCollectedMoneyAndAlreadyHeldRefunds() {
        when(payments.findReturnCandidates(ORDER)).thenReturn(List.of(row("id", 9L, "returnNumber", "RT-9", "receivedValue", "500000.00", "invalidLines", 0)));
        when(payments.countOverclaimedItems(ORDER)).thenReturn(0);
        when(payments.sumCollected(ORDER)).thenReturn(new BigDecimal("400000.00"));
        var order = row("id", ORDER, "subtotal", "1000000.00", "discountAmount", "0.00", "grandTotal", "1000000.00");
        var held = List.<Map<String,Object>>of(row("id", 1L, "paymentId", PAYMENT, "returnRequestId", 9L, "status", "PENDING", "amount", "100000.00"));

        var eligible = new RefundPolicy(payments).eligibleReturns(order, held).get(0);
        assertEquals("400000.00", eligible.get("refundableAmount"));
        assertEquals("300000.00", eligible.get("availableRefundAmount"));
    }

    @Test void orderTotalsComeFromSucceededPaymentsAndRefundStatuses() {
        when(payments.sumCollected(ORDER)).thenReturn(new BigDecimal("900000.00"));
        when(payments.refundTotals(ORDER)).thenReturn(new PaymentRepository.RefundTotals(new BigDecimal("100000.00"), new BigDecimal("50000.00")));
        var service = new PaymentQueryService(payments, mock(CheckoutQuoteService.class), mock(OrderAdminAccess.class),
                mock(BankTransferSettings.class), clock, mock(SePaySettings.class), mock(SePayPayments.class));

        var totals = service.totals(ORDER);
        assertEquals(new BigDecimal("900000.00"), totals.collected());
        assertEquals(new BigDecimal("150000.00"), totals.held());
    }
}
