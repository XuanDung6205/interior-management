package org.example.eshop.commerce.inventory;

import org.example.eshop.commerce.cache.CommerceReadCache;
import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.inventory.ShipmentLifecycleRepository.OrderOwner;
import org.example.eshop.commerce.inventory.ShipmentLifecycleRepository.ShipmentRow;
import org.example.eshop.commerce.order.OrderCompletionPolicy;
import org.example.eshop.commerce.order.OrderLifecycleService;
import org.example.eshop.commerce.port.CommerceActor;
import org.example.eshop.commerce.port.CurrentActorPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ShipmentLifecycleServiceTest {
    private static final long STAFF = 7L, CUSTOMER = 42L, ORDER = 100L, SHIPMENT = 30L;
    private ShipmentLifecycleRepository repository;
    private ShipmentLifecycleService service;

    @BeforeEach void setUp() {
        repository = mock(ShipmentLifecycleRepository.class);
        var actors = mock(CurrentActorPort.class);
        when(actors.currentActor()).thenReturn(new CommerceActor(STAFF, null, Set.of("STAFF")));
        when(repository.lockUser(anyLong())).thenReturn(true);
        when(repository.findStatusChangeByKey(any())).thenReturn(Optional.empty());
        when(repository.findOwner(eq(ORDER), anyBoolean())).thenReturn(Optional.of(new OrderOwner(ORDER, CUSTOMER, "PROCESSING", null)));
        service = new ShipmentLifecycleService(repository, actors,
                Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC),
                mock(OrderCompletionPolicy.class), mock(OrderLifecycleService.class), mock(CommerceReadCache.class));
    }

    @Test void unknownStatusFilterIsRejected() {
        var error = assertThrows(CommerceException.class, () -> service.list(0, 20, "LOST"));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        verify(repository, never()).findShipments(any(), anyInt(), anyLong());
    }

    @Test void shipmentInTransitCannotJumpToReturned() {
        when(repository.findShipment(eq(SHIPMENT), anyBoolean())).thenReturn(Optional.of(new ShipmentRow(SHIPMENT, ORDER, 1L, "IN_TRANSIT")));
        var error = assertThrows(CommerceException.class,
                () -> service.changeStatus(SHIPMENT, new ShipmentStatusRequest("RETURNED", "Khách không nhận"), "key-12345"));
        assertEquals("SHIPMENT_STATUS_CONFLICT", error.getCode());
        verify(repository, never()).updateStatus(anyLong(), any(), any(), any(), any());
    }

    @Test void returnedShipmentWithoutItemsIsRejectedBeforeChangingStatus() {
        when(repository.findShipment(eq(SHIPMENT), anyBoolean())).thenReturn(Optional.of(new ShipmentRow(SHIPMENT, ORDER, 1L, "FAILED")));
        when(repository.lockShipmentLines(SHIPMENT)).thenReturn(java.util.List.of());
        var error = assertThrows(CommerceException.class,
                () -> service.changeStatus(SHIPMENT, new ShipmentStatusRequest("RETURNED", "Hoàn về kho"), "key-12345"));
        assertEquals("SHIPMENT_EMPTY", error.getCode());
        verify(repository, never()).updateStatus(anyLong(), any(), any(), any(), any());
    }
}
