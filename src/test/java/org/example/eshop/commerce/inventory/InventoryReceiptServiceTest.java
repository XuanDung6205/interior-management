package org.example.eshop.commerce.inventory;

import org.example.eshop.commerce.cache.CommerceReadCache;
import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.inventory.InventoryReceiptRepository.ExistingReceipt;
import org.example.eshop.commerce.inventory.InventoryReceiptRepository.WarehouseState;
import org.example.eshop.commerce.port.CommerceActor;
import org.example.eshop.commerce.port.CurrentActorPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InventoryReceiptServiceTest {
    private static final long STAFF = 7L;
    private final InventoryReceiptRequest request = new InventoryReceiptRequest(1L, 11L, 5, " PN-01 ", " Nhập hàng ");
    private InventoryReceiptRepository repository;
    private CurrentActorPort actors;
    private InventoryReceiptService service;

    @BeforeEach void setUp() {
        repository = mock(InventoryReceiptRepository.class);
        actors = mock(CurrentActorPort.class);
        when(actors.currentActor()).thenReturn(new CommerceActor(STAFF, null, Set.of("STAFF")));
        when(repository.lockUser(STAFF)).thenReturn(true);
        service = new InventoryReceiptService(repository, actors,
                Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC), mock(CommerceReadCache.class));
    }

    @Test void customersCannotReceiveStock() {
        when(actors.currentActor()).thenReturn(new CommerceActor(3L, null, Set.of("CUSTOMER")));
        var error = assertThrows(CommerceException.class, () -> service.receive(request, "key-12345"));
        assertEquals("FORBIDDEN", error.getCode());
        verifyNoInteractions(repository);
    }

    @Test void repeatedKeyWithSameReceiptReturnsTheFirstResult() {
        when(repository.findReceiptByKey("receipt:7:key-12345"))
                .thenReturn(Optional.of(new ExistingReceipt(99L, 1L, 11L, 5, "PN-01", "Nhập hàng", STAFF)));
        service.receive(request, "key-12345");
        verify(repository).view(99L, true);
        verify(repository, never()).insertReceipt(anyLong(), anyLong(), anyInt(), any(), any(), any(), anyLong(), any());
    }

    @Test void repeatedKeyWithDifferentQuantityIsAConflict() {
        when(repository.findReceiptByKey("receipt:7:key-12345"))
                .thenReturn(Optional.of(new ExistingReceipt(99L, 1L, 11L, 4, "PN-01", "Nhập hàng", STAFF)));
        var error = assertThrows(CommerceException.class, () -> service.receive(request, "key-12345"));
        assertEquals("IDEMPOTENCY_CONFLICT", error.getCode());
    }

    @Test void inactiveWarehouseCannotReceiveStock() {
        when(repository.findReceiptByKey(any())).thenReturn(Optional.empty());
        when(repository.lockWarehouseShared(1L)).thenReturn(Optional.of(new WarehouseState("MAIN", false)));
        var error = assertThrows(CommerceException.class, () -> service.receive(request, "key-12345"));
        assertEquals("WAREHOUSE_INACTIVE", error.getCode());
        verify(repository, never()).ensureBalance(anyLong(), anyLong());
    }
}
