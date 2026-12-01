package org.example.eshop.commerce.catalog;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** DTOs returned by the public catalog API. Prices are strings with two decimals. */
public final class PublicCatalogResponses {
    private PublicCatalogResponses() {}

    public record Category(Long id, String name, String slug, Long parentId) {}
    public record Facets(List<Category> categories, List<Map<String,Object>> rooms, List<Map<String,Object>> brands,
                         List<Map<String,Object>> materials, List<Map<String,Object>> collections,
                         List<String> colors, List<String> sizes) {}
    public record ProductCard(Long id, String slug, String name, String shortDescription, String categoryName,
                              String categorySlug, Long variantId, String sku, String price, String compareAtPrice,
                              String imageUrl, int availableQuantity) {}
    public record CatalogPage(List<ProductCard> items, int page, int size, long totalElements, int totalPages) {}
    public record ProductImage(String url, String altText, Long variantId) {}
    public record Specification(String name, String value, String unit) {}
    public record Variant(Long id, String sku, String name, String colorName, String colorHex, String sizeLabel,
                          BigDecimal widthMm, BigDecimal depthMm, BigDecimal heightMm, BigDecimal weightKg,
                          String price, String compareAtPrice, int leadTimeDays, int availableQuantity,
                          List<String> materials) {}
    public record ProductDetail(Long id, String slug, String name, String shortDescription, String description,
                                String careInstructions, String categoryName, String categorySlug, String brandName,
                                int warrantyMonths, boolean assemblyRequired, List<ProductImage> images,
                                List<Specification> specifications, List<Variant> variants) {}
}
