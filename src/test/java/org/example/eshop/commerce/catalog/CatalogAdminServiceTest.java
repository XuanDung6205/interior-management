package org.example.eshop.commerce.catalog;

import org.example.eshop.commerce.cache.CommerceReadCache;
import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.port.CurrentActorPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CatalogAdminServiceTest {
    private CatalogAdminRepository repository;
    private CatalogAdminService service;

    @BeforeEach void setUp() {
        repository = mock(CatalogAdminRepository.class);
        service = new CatalogAdminService(repository, mock(CatalogCache.class), mock(CommerceReadCache.class), mock(CurrentActorPort.class), new ObjectMapper());
    }

    private static Map<String,Object> category(long id, Long parent) {
        var row = new HashMap<String,Object>();
        row.put("id", id);
        row.put("parent_id", parent);
        row.put("is_active", true);
        return row;
    }

    @Test void categoryCannotBecomeTheChildOfItsOwnDescendant() {
        // 1 is the parent of 2; making 2 the parent of 1 would form a cycle.
        when(repository.lockCategoryTree()).thenReturn(List.of(category(1, null), category(2, 1L)));
        when(repository.exists("categories", 1L)).thenReturn(true);
        var change = new CatalogRequests.Taxonomy("Phòng khách", "phong-khach", null, 2L, null, null, null, null, 0, true);

        var error = assertThrows(CommerceException.class, () -> service.saveTaxonomy("categories", 1L, change));
        assertEquals("VALIDATION_ERROR", error.getCode());
        verify(repository, never()).update(any(), anyLong(), any());
    }

    @Test void unknownTaxonomyKindIsRejectedBeforeTouchingTheDatabase() {
        var change = new CatalogRequests.Taxonomy("X", "x", null, null, null, null, null, null, 0, true);
        assertThrows(CommerceException.class, () -> service.saveTaxonomy("users", null, change));
        verifyNoInteractions(repository);
    }
}
