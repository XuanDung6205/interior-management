package org.example.eshop.commerce.inventory;

import org.example.eshop.commerce.order.OrderAdminAccess;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InventoryReconciliationServiceTest {
    @Test void onlyBalancesThatDifferFromMovementsAreRecordedAsDiscrepancies() {
        var repository = mock(InventoryReconciliationRepository.class);
        var now = LocalDateTime.of(2026, 12, 1, 0, 0);
        var matching = Map.<String,Object>of("warehouseId", 1L, "variantId", 11L, "onHand", 5L, "reserved", 1L, "expectedOnHand", 5L, "expectedReserved", 1L);
        var drifted = Map.<String,Object>of("warehouseId", 1L, "variantId", 12L, "onHand", 9L, "reserved", 0L, "expectedOnHand", 7L, "expectedReserved", 0L);
        when(repository.balancesWithExpectedValues()).thenReturn(List.of(matching, drifted));
        when(repository.insertRun(now, 2, 1, null)).thenReturn(50L);
        when(repository.findRun(50L)).thenReturn(Map.of("id", 50L));
        var service = new InventoryReconciliationService(repository, mock(OrderAdminAccess.class),
                Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC));

        var report = service.run(null);

        verify(repository).captureMissingBaselines(now);
        verify(repository).insertLine(50L, 1L, 12L, 9L, 7L, 0L, 0L);
        verify(repository, times(1)).insertLine(anyLong(), anyLong(), anyLong(), anyLong(), anyLong(), anyLong(), anyLong());
        assertEquals(Map.of("id", 50L), report.get("run"));
    }
}
