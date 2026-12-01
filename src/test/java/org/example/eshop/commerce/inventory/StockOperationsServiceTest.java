package org.example.eshop.commerce.inventory;

import org.example.eshop.commerce.cache.CommerceReadCache;
import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.inventory.StockOperationsRepository.Balance;
import org.example.eshop.commerce.inventory.StockOperationsRepository.Warehouse;
import org.example.eshop.commerce.port.CommerceActor;
import org.example.eshop.commerce.port.CurrentActorPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StockOperationsServiceTest {
    private static final long STAFF = 7L, VARIANT = 11L;
    private StockOperationsRepository repository;
    private StockOperationsService service;

    @BeforeEach void setUp() {
        repository = mock(StockOperationsRepository.class);
        var actors = mock(CurrentActorPort.class);
        when(actors.currentActor()).thenReturn(new CommerceActor(STAFF, null, Set.of("ADMIN")));
        when(repository.lockUser(STAFF)).thenReturn(true);
        when(repository.findMovementByKey(any())).thenReturn(Optional.empty());
        when(repository.variantExists(VARIANT)).thenReturn(true);
        when(repository.lockWarehousesShared(anyList())).thenAnswer(call -> {
            List<Long> ids = call.getArgument(0);
            return ids.stream().map(id -> new Warehouse(id, true)).toList();
        });
        when(repository.updateOnHand(any(), anyInt())).thenReturn(1);
        when(repository.findBalanceView(anyLong(), anyLong())).thenAnswer(call -> Optional.of(
                new InventoryResponses.StockBalanceView(call.getArgument(0), "KHO", VARIANT, "SKU-11", 0, 0, 0)));
        service = new StockOperationsService(repository, actors,
                Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC), mock(CommerceReadCache.class));
    }

    @Test void adjustmentCannotTakeStockBelowWhatOrdersHold() {
        when(repository.lockBalance(1L, VARIANT)).thenReturn(new Balance(1L, VARIANT, 10, 8, 3L));
        var request = new StockAdjustmentRequest(1L, VARIANT, -3, "DC-01", "Hàng hỏng");
        var error = assertThrows(CommerceException.class, () -> service.adjust(request, "key-12345"));
        assertEquals("STOCK_RESERVED", error.getCode());
        verify(repository, never()).updateOnHand(any(), anyInt());
    }

    @Test void transferLocksBalancesInWarehouseIdOrderToAvoidDeadlocks() {
        when(repository.lockBalance(2L, VARIANT)).thenReturn(new Balance(2L, VARIANT, 0, 0, 1L));
        when(repository.lockBalance(5L, VARIANT)).thenReturn(new Balance(5L, VARIANT, 10, 0, 1L));
        service.transfer(new StockTransferRequest(5L, 2L, VARIANT, 4, "CK-01", "Chuyển kho"), "key-12345");

        InOrder order = inOrder(repository);
        order.verify(repository).lockBalance(2L, VARIANT);
        order.verify(repository).lockBalance(5L, VARIANT);
        verify(repository).updateOnHand(new Balance(5L, VARIANT, 10, 0, 1L), -4);
        verify(repository).updateOnHand(new Balance(2L, VARIANT, 0, 0, 1L), 4);
    }

    @Test void transferNeedsEnoughUnreservedStockAtTheSource() {
        when(repository.lockBalance(2L, VARIANT)).thenReturn(new Balance(2L, VARIANT, 0, 0, 1L));
        when(repository.lockBalance(5L, VARIANT)).thenReturn(new Balance(5L, VARIANT, 10, 8, 1L));
        var request = new StockTransferRequest(5L, 2L, VARIANT, 4, "CK-01", "Chuyển kho");
        var error = assertThrows(CommerceException.class, () -> service.transfer(request, "key-12345"));
        assertEquals("STOCK_UNAVAILABLE", error.getCode());
        verify(repository, never()).updateOnHand(any(), anyInt());
    }
}
