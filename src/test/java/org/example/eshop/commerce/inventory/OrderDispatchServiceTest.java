package org.example.eshop.commerce.inventory;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.inventory.OrderDispatchRepository.OrderRow;
import org.example.eshop.commerce.order.OrderLifecycleService;
import org.example.eshop.commerce.port.CommerceActor;
import org.example.eshop.commerce.port.CurrentActorPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrderDispatchServiceTest {
    private static final long STAFF = 7L, CUSTOMER = 42L, ORDER = 100L;
    private final OrderDispatchRequest request = new OrderDispatchRequest(1L, "GHN", "GHN-001", null);
    private OrderDispatchRepository repository;
    private OrderDispatchService service;

    @BeforeEach void setUp() {
        repository = mock(OrderDispatchRepository.class);
        var actors = mock(CurrentActorPort.class);
        when(actors.currentActor()).thenReturn(new CommerceActor(STAFF, null, Set.of("STAFF")));
        when(repository.findShipmentByKey(any())).thenReturn(Optional.empty());
        when(repository.grandTotal(ORDER)).thenReturn(new BigDecimal("1000000.00"));
        when(repository.lockWarehousesShared()).thenReturn(List.of(Map.entry(1L, true)));
        service = new OrderDispatchService(repository, actors,
                Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC), mock(OrderLifecycleService.class));
    }

    private void order(String status) {
        var row = new OrderRow(ORDER, CUSTOMER, "NN-100", status, null, false);
        when(repository.findOrder(eq(ORDER), anyBoolean())).thenReturn(Optional.of(row));
    }

    @Test void orderWithoutVerifiedPaymentIsNotDispatched() {
        order("CONFIRMED");
        when(repository.coveredAmount(eq(ORDER), any())).thenReturn(new BigDecimal("200000.00"));
        var error = assertThrows(CommerceException.class, () -> service.dispatch(ORDER, request, "key-12345"));
        assertEquals("PAYMENT_UNVERIFIED", error.getCode());
        verify(repository, never()).insertShipment(anyLong(), any(), any(), any(), anyBoolean());
    }

    @Test void completedOrderCannotBeDispatched() {
        order("COMPLETED");
        var error = assertThrows(CommerceException.class, () -> service.dispatch(ORDER, request, "key-12345"));
        assertEquals("ORDER_NOT_DISPATCHABLE", error.getCode());
    }

    @Test void warehouseWithoutHeldStockForTheOrderIsRejected() {
        order("CONFIRMED");
        when(repository.coveredAmount(eq(ORDER), any())).thenReturn(new BigDecimal("1000000.00"));
        when(repository.lockHolds(ORDER)).thenReturn(List.of());
        var error = assertThrows(CommerceException.class, () -> service.dispatch(ORDER, request, "key-12345"));
        assertEquals("NO_HELD_STOCK", error.getCode());
    }

    @Test void customerAndStaffRowsAreLockedInIdOrder() {
        order("COMPLETED");
        assertThrows(CommerceException.class, () -> service.dispatch(ORDER, request, "key-12345"));
        var order = inOrder(repository);
        order.verify(repository).lockUser(STAFF);
        order.verify(repository).lockUser(CUSTOMER);
    }
}
