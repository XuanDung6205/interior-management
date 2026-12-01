package org.example.eshop.commerce.payment;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.integration.DatabaseInfoRepository;
import org.example.eshop.commerce.order.OrderAdminAccess;
import org.example.eshop.commerce.order.OrderCancellationService;
import org.example.eshop.commerce.port.OrderAuditPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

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

/** SePay rules with the database replaced by mocked repositories. */
class SePayServicesUnitTest {
    private static final long STAFF = 7L, CUSTOMER = 42L, ORDER = 100L, PAYMENT = 5L, EVENT = 77L;
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC);
    private SePayRepository sepay;
    private PaymentRepository payments;

    @BeforeEach void setUp() {
        sepay = mock(SePayRepository.class);
        payments = mock(PaymentRepository.class);
    }

    private static Map<String,Object> row(Object... pairs) {
        var map = new HashMap<String,Object>();
        for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], pairs[i + 1]);
        return map;
    }

    private SePayEventReviewService review() {
        var access = mock(OrderAdminAccess.class);
        when(access.requireStaff()).thenReturn(STAFF);
        return new SePayEventReviewService(sepay, access, clock);
    }

    @Test void onlyFailedOrUnmatchedEventsCanBeReviewed() {
        when(sepay.lockEventForReview(EVENT)).thenReturn(List.of(row("id", EVENT, "status", "PROCESSED")));
        var error = assertThrows(CommerceException.class, () -> review().review(EVENT, "Đã kiểm tra", "OPEN"));
        assertEquals("SEPAY_EVENT_NOT_REVIEWABLE", error.getCode());
        verify(sepay, never()).markEventReviewed(anyLong(), any(), anyLong(), any());
    }

    @Test void anotherStaffMemberCannotOverwriteAReview() {
        when(sepay.lockEventForReview(EVENT)).thenReturn(List.of(row("id", EVENT, "status", "FAILED",
                "reviewNote", "Ghi chú cũ", "reviewedBy", 8L, "reviewedAt", "2026-11-30T00:00:00Z")));
        var error = assertThrows(CommerceException.class, () -> review().review(EVENT, "Ghi chú cũ", "OPEN"));
        assertEquals("SEPAY_REVIEW_CONFLICT", error.getCode());
    }

    @Test void transferWithAnUnknownPaymentCodeIsKeptAsIgnored() {
        when(sepay.findPaymentsByCode("DH00000099")).thenReturn(List.of());
        when(sepay.lockEvent("api:1")).thenReturn(row("id", EVENT, "payload", "{\"code\":\"DH00000099\"}", "processing_status", "RECEIVED"));
        var transfer = mock(SePayTransfer.class);
        when(transfer.code()).thenReturn("DH00000099");
        when(transfer.eventId()).thenReturn("api:1");
        when(transfer.facts()).thenReturn(Map.of("code", "DH00000099"));
        var service = new SePayEventService(sepay, payments, mock(OrderAuditPort.class), new ObjectMapper(), clock);

        var result = service.process(transfer, null);

        assertEquals("IGNORED", result.get("processingStatus"));
        verify(sepay).finishEvent(eq(EVENT), eq("IGNORED"), eq("UNKNOWN_PAYMENT_CODE"), any());
        verify(sepay, never()).markPaymentSucceeded(anyLong(), any(), any());
    }

    @Test void gatewayOrderIsNotAutoCancelledWhenItHasMoreThanOnePaymentAttempt() {
        var cancellation = mock(OrderCancellationService.class);
        when(sepay.findOrderIdOfGatewayPayment(PAYMENT)).thenReturn(ORDER);
        when(payments.findOrderOwner(ORDER)).thenReturn(Optional.of(CUSTOMER));
        when(payments.lockOrder(ORDER)).thenReturn(row("id", ORDER, "status", "PENDING_CONFIRMATION"));
        when(payments.findCouponId(ORDER)).thenReturn(Optional.empty());
        when(sepay.lockOrderPaymentDeadlines(ORDER)).thenReturn(List.of(
                row("id", PAYMENT, "status", "PENDING", "expiresAt", "2026-11-30T00:00:00Z"),
                row("id", 6L, "status", "PENDING", "expiresAt", "2026-11-30T00:00:00Z")));
        var collection = new SePayGatewayCollection(sepay, payments, mock(OrderAuditPort.class), new ObjectMapper(), clock, cancellation);

        assertFalse(collection.expire(PAYMENT));
        verify(cancellation, never()).cancelExpiredLocked(anyLong(), any());
    }

    @Test void demoBankDetailsAreRefusedOnANonTestDatabase() {
        var database = mock(DatabaseInfoRepository.class);
        when(database.currentDatabaseName()).thenReturn("furniture_shop");
        assertThrows(IllegalStateException.class, () -> new BankTransferSettings(database, "DEMO", "", "", ""));
        when(database.currentDatabaseName()).thenReturn("furniture_shop_test_local");
        assertEquals(true, new BankTransferSettings(database, "DEMO", "", "", "").forOrder("NN-1").get("isDemo"));
    }
}
