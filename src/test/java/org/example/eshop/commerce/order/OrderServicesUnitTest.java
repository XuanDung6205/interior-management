package org.example.eshop.commerce.order;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.order.OrderRepository.OwnerRow;
import org.example.eshop.commerce.port.CommerceActor;
import org.example.eshop.commerce.port.CurrentActorPort;
import org.example.eshop.commerce.port.InventoryPort;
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
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Business rules of the order services, with the database replaced by a mocked OrderRepository. */
class OrderServicesUnitTest {
    private static final long STAFF = 7L, CUSTOMER = 42L, ORDER = 100L;
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC);
    private OrderRepository orders;
    private CurrentActorPort actors;

    @BeforeEach void setUp() {
        orders = mock(OrderRepository.class);
        actors = mock(CurrentActorPort.class);
        when(actors.currentActor()).thenReturn(new CommerceActor(STAFF, null, Set.of("STAFF")));
    }

    private static Map<String,Object> order(String status) {
        var row = new HashMap<String,Object>();
        row.put("id", ORDER);
        row.put("status", status);
        return row;
    }

    // ---- OrderAdminAccess

    @Test void adminLockFailsWhenTheOrderOwnerChangedWhileWaitingForLocks() {
        var access = new OrderAdminAccess(actors, orders);
        when(orders.findOwner(ORDER)).thenReturn(Optional.of(new OwnerRow(CUSTOMER)));
        when(orders.find(ORDER, true)).thenReturn(order("CONFIRMED"));
        when(orders.currentOwnerId(ORDER)).thenReturn(43L);
        var error = assertThrows(CommerceException.class, () -> access.lock(ORDER, STAFF));
        assertEquals("ORDER_OWNER_CHANGED", error.getCode());
    }

    @Test void adminLockTakesUserLocksInIdOrderBeforeTheOrder() {
        var access = new OrderAdminAccess(actors, orders);
        when(orders.findOwner(ORDER)).thenReturn(Optional.of(new OwnerRow(3L)));
        when(orders.find(ORDER, true)).thenReturn(order("CONFIRMED"));
        when(orders.currentOwnerId(ORDER)).thenReturn(3L);
        access.lock(ORDER, STAFF);
        var inOrder = inOrder(orders);
        inOrder.verify(orders).lockUser(3L);
        inOrder.verify(orders).lockUser(STAFF);
        inOrder.verify(orders).find(ORDER, true);
    }

    // ---- OrderLifecycleService

    private OrderLifecycleService lifecycle(OrderLifecyclePolicy policy, AdminOrderQueryService queries) {
        var access = mock(OrderAdminAccess.class);
        when(access.requireStaff()).thenReturn(STAFF);
        when(access.lock(ORDER, STAFF)).thenReturn(order("CONFIRMED"));
        return new OrderLifecycleService(orders, access, policy, queries, mock(OrderCancellationService.class), mock(OrderAuditPort.class), clock);
    }

    @Test void transitionFromAStaleStatusIsRejected() {
        var service = lifecycle(mock(OrderLifecyclePolicy.class), mock(AdminOrderQueryService.class));
        var error = assertThrows(CommerceException.class, () -> service.transition(ORDER, "PENDING_CONFIRMATION", "CANCELLED", "Khách đổi ý"));
        assertEquals("ORDER_STATE_CHANGED", error.getCode());
        verify(orders, never()).updateStatus(anyLong(), any(), any());
    }

    @Test void repeatingAnAppliedTransitionReturnsTheOrderWithoutWritingAgain() {
        var queries = mock(AdminOrderQueryService.class);
        when(queries.detail(ORDER)).thenReturn(Map.of("id", ORDER));
        when(orders.countHistory(ORDER, "PENDING_CONFIRMATION", "CONFIRMED")).thenReturn(1);
        var service = lifecycle(mock(OrderLifecyclePolicy.class), queries);

        assertEquals(Map.of("id", ORDER), service.transition(ORDER, "PENDING_CONFIRMATION", "CONFIRMED", null));
        verify(orders, never()).updateStatus(anyLong(), any(), any());
        verify(orders, never()).insertHistory(anyLong(), any(), any(), any(), any(), any());
    }

    // ---- OrderCancellationService

    private OrderCancellationService cancellation(InventoryPort inventory) {
        return new OrderCancellationService(orders, mock(CheckoutQuoteService.class), mock(OrderQueryService.class),
                inventory, clock, mock(OrderAuditPort.class));
    }

    @Test void dispatchedOrderCannotBeCancelledAndKeepsItsStock() {
        var inventory = mock(InventoryPort.class);
        when(orders.find(ORDER, true)).thenReturn(order("CONFIRMED"));
        when(orders.isDispatched(ORDER)).thenReturn(true);
        var error = assertThrows(CommerceException.class, () -> cancellation(inventory).cancelLocked(ORDER, CUSTOMER, "Đổi ý", false));
        assertEquals("ORDER_NOT_CANCELLABLE", error.getCode());
        verify(inventory, never()).releaseOrder(anyLong());
    }

    @Test void cancellingAPaidOrderRefundsOnlyWhatIsNotAlreadyBeingRefunded() {
        when(orders.find(ORDER, true)).thenReturn(order("CONFIRMED"));
        when(orders.findCouponId(ORDER)).thenReturn(Optional.empty());
        when(orders.lockPayments(ORDER)).thenReturn(List.of(Map.of("id", 5L, "status", "SUCCEEDED", "amount", "1000000.00", "currency", "VND", "provider", "SEPAY")));
        when(orders.heldRefundAmount(5L)).thenReturn(new BigDecimal("300000.00"));

        cancellation(mock(InventoryPort.class)).cancelLocked(ORDER, CUSTOMER, "Đổi ý", false);

        verify(orders).insertCancellationRefund(eq(ORDER), eq(5L), eq("SEPAY"), eq(new BigDecimal("700000.00")), eq("VND"), eq("Hủy đơn: Đổi ý"), any());
        verify(orders).markCancelled(eq(ORDER), eq("Đổi ý"), any());
    }

    // ---- OrderExpiryService

    @Test void onlyUnpaidCodOrdersExpire() {
        var cancel = mock(OrderCancellationService.class);
        var expiry = new OrderExpiryService(orders, cancel, clock);
        when(orders.findOwner(ORDER)).thenReturn(Optional.of(new OwnerRow(CUSTOMER)));
        var header = new HashMap<String,Object>();
        header.put("status", "PENDING_CONFIRMATION");
        header.put("grand_total", new BigDecimal("500000.00"));
        header.put("confirmation_expires_at", java.sql.Timestamp.valueOf("2026-11-30 00:00:00"));
        when(orders.findExpiryHeader(ORDER)).thenReturn(header);
        when(orders.findCouponId(ORDER)).thenReturn(Optional.empty());
        when(orders.lockPaymentKinds(ORDER)).thenReturn(List.of(Map.of("method", "ONLINE", "provider", "SEPAY_PG", "status", "PENDING")));

        assertFalse(expiry.expire(ORDER));
        verify(cancel, never()).cancelExpiredLocked(anyLong(), any());
    }
}
