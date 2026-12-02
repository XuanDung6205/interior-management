package org.example.eshop.commerce.catalog;

import org.example.eshop.commerce.catalog.PublicCatalogResponses.CatalogPage;
import org.example.eshop.commerce.catalog.PublicCatalogResponses.ProductCard;
import org.example.eshop.commerce.catalog.PublicCatalogResponses.ProductDetail;
import org.example.eshop.commerce.catalog.PublicCatalogResponses.Variant;
import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.port.InventoryPort;
import org.example.eshop.commerce.vector.CatalogVectorSearch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PublicCatalogServiceTest {
    private PublicCatalogRepository repository;
    private InventoryPort inventory;
    private CatalogVectorSearch vectorSearch;
    private PublicCatalogService service;

    @BeforeEach void setUp() {
        repository = mock(PublicCatalogRepository.class);
        inventory = mock(InventoryPort.class);
        vectorSearch = mock(CatalogVectorSearch.class);
        var cacheDisabled = new CatalogCache(mock(StringRedisTemplate.class), new ObjectMapper(), false, "unit-test");
        service = new PublicCatalogService(repository, inventory, cacheDisabled, vectorSearch);
    }

    private static CommerceException rejected(Runnable call) {
        return assertThrows(CommerceException.class, call::run);
    }

    @Test void rejectsInvalidFiltersBeforeQueryingTheDatabase() {
        for (var filters : List.of(
                Map.of("unknown", "1"),
                Map.of("page", "-1"),
                Map.of("size", "101"),
                Map.of("page", "abc"),
                Map.of("sort", "random"),
                Map.of("minPrice", "500", "maxPrice", "100"),
                Map.of("minWidth", "-3"),
                Map.of("query", "x".repeat(201)))) {
            var error = rejected(() -> service.products(filters));
            assertEquals(HttpStatus.BAD_REQUEST, error.getStatus(), filters.toString());
        }
        verifyNoInteractions(repository, inventory, vectorSearch);
    }

    @Test void replacesCachedStockWithLiveAvailability() {
        var card = new ProductCard(1L, "ban-go", "Bàn gỗ", null, "Bàn", "ban", 11L, "SKU-11", "100.00", null, null, 0);
        when(repository.findProducts(anyMap(), eq(0), eq(12))).thenReturn(new CatalogPage(List.of(card), 0, 12, 1, 1));
        when(inventory.availableQuantities(Set.of(11L))).thenReturn(Map.of(11L, 7));

        var page = service.products(Map.of("query", "  bàn  "));

        assertEquals(7, page.items().get(0).availableQuantity());
        verify(repository).findProducts(Map.of("query", "bàn"), 0, 12);
        verify(vectorSearch).searchProducts("bàn",20);
    }

    @Test void exactSkuUsesExactCatalogLookupWithoutEmbeddingTheSku() {
        var card = new ProductCard(1L, "ban-go", "Bàn gỗ", null, "Bàn", "ban", 11L, "SKU-11", "100.00", null, null, 0);
        when(repository.hasActiveExactSku("SKU-11")).thenReturn(true);
        when(repository.findProducts(anyMap(),eq(0),eq(12),isNull(),eq("SKU-11")))
                .thenReturn(new CatalogPage(List.of(card),0,12,1,1));
        when(inventory.availableQuantities(Set.of(11L))).thenReturn(Map.of(11L,3));

        var page=service.products(Map.of("query","  SKU-11 "));

        assertEquals("SKU-11",page.items().get(0).sku());
        assertEquals(3,page.items().get(0).availableQuantity());
        verify(repository).findProducts(Map.of("query","SKU-11"),0,12,null,"SKU-11");
        verify(vectorSearch,never()).searchProducts(anyString(),anyInt());
    }

    @Test void semanticResultsConstrainAndRankTheCatalogQuery() {
        var card = new ProductCard(1L, "sofa", "Sofa", null, "Phòng khách", "phong-khach", 11L, "SOFA-1", "100.00", null, null, 0);
        var ids=List.of(1L,2L);
        when(vectorSearch.searchProducts("sofa thư giãn",20)).thenReturn(ids);
        when(repository.findProducts(anyMap(),eq(0),eq(12),eq(ids),isNull()))
                .thenReturn(new CatalogPage(List.of(card),0,12,1,1));
        when(inventory.availableQuantities(Set.of(11L))).thenReturn(Map.of(11L,5));

        var page=service.products(Map.of("query","sofa thư giãn"));

        assertEquals(1,page.totalElements());
        verify(repository).findProducts(Map.of("query","sofa thư giãn"),0,12,ids,null);
        verify(repository,never()).findProducts(Map.of("query","sofa thư giãn"),0,12);
    }

    @Test void unknownProductOrProductWithoutActiveSkuIsNotFound() {
        when(repository.findProduct("missing")).thenReturn(Optional.empty());
        assertEquals(HttpStatus.NOT_FOUND, rejected(() -> service.product("missing")).getStatus());

        var noSku = new ProductDetail(1L, "ban", "Bàn", null, null, null, "Bàn", "ban", null, 12, false, List.of(), List.of(), List.of());
        when(repository.findProduct("ban")).thenReturn(Optional.of(noSku));
        assertEquals("PRODUCT_NOT_FOUND", rejected(() -> service.product("ban")).getCode());

        assertEquals(HttpStatus.NOT_FOUND, rejected(() -> service.product("x".repeat(221))).getStatus());
    }

    @Test void productDetailShowsLiveStockPerSku() {
        var variant = new Variant(5L, "SKU-5", "Nâu", "Nâu", null, null, null, null, null, null, "200.00", null, 3, 0, List.of("Gỗ sồi"));
        var detail = new ProductDetail(1L, "ban", "Bàn", null, null, null, "Bàn", "ban", null, 12, false, List.of(), List.of(), List.of(variant));
        when(repository.findProduct("ban")).thenReturn(Optional.of(detail));
        when(inventory.availableQuantities(Set.of(5L))).thenReturn(Map.of(5L, 4));

        assertEquals(4, service.product("ban").variants().get(0).availableQuantity());
    }
}
