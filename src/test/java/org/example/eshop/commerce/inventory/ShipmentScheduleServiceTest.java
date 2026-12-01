package org.example.eshop.commerce.inventory;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.inventory.ShipmentScheduleRepository.ShipmentRow;
import org.example.eshop.commerce.order.OrderAdminAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ShipmentScheduleServiceTest {
    private static final long STAFF = 7L, ORDER = 100L, SHIPMENT = 30L;
    private ShipmentScheduleRepository repository;
    private ShipmentScheduleService service;

    @BeforeEach void setUp() {
        repository = mock(ShipmentScheduleRepository.class);
        var access = mock(OrderAdminAccess.class);
        when(access.requireStaff()).thenReturn(STAFF);
        when(access.lock(ORDER, STAFF)).thenReturn(Map.of("status", "PROCESSING", "assemblyRequested", true));
        when(repository.findScheduleChangeByKey(any())).thenReturn(Optional.empty());
        service = new ShipmentScheduleService(repository, access,
                Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC), mock(ShipmentLifecycleService.class));
    }

    @Test void deliveryWindowLongerThanOneDayIsRejected() {
        when(repository.findShipment(eq(SHIPMENT), anyBoolean())).thenReturn(Optional.of(new ShipmentRow(ORDER, "IN_TRANSIT", false, "NOT_REQUIRED")));
        var request = new ShipmentScheduleRequest("DELIVERY", "2026-12-02T08:00:00Z", "2026-12-03T09:00:00Z", null, null);
        var error = assertThrows(CommerceException.class, () -> service.schedule(SHIPMENT, request, "key-12345"));
        assertEquals("INVALID_SHIPMENT_SCHEDULE", error.getCode());
        verify(repository, never()).updateDeliveryWindow(anyLong(), any(), any(), any());
    }

    @Test void installerMustBeAnActiveStaffMember() {
        when(repository.findShipment(eq(SHIPMENT), anyBoolean())).thenReturn(Optional.of(new ShipmentRow(ORDER, "DELIVERED", true, "PENDING")));
        when(repository.isEligibleInstaller(55L)).thenReturn(false);
        var request = new ShipmentScheduleRequest("INSTALLATION", null, null, "2026-12-03T09:00:00Z", 55L);
        var error = assertThrows(CommerceException.class, () -> service.schedule(SHIPMENT, request, "key-12345"));
        assertEquals("INVALID_INSTALLER", error.getCode());
        verify(repository, never()).updateInstallation(anyLong(), any(), any(), any());
    }
}
