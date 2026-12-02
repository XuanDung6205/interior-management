package org.example.eshop.commerce.catalog;

import org.example.eshop.commerce.catalog.PublicCatalogResponses.*;
import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.port.InventoryPort;
import org.example.eshop.commerce.vector.CatalogVectorSearch;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Public catalog reads: validates filters, caches catalog data and adds live stock.
 * Stock is never taken from the cache, so a cached page still shows current availability.
 */
@Service
public class PublicCatalogService {
    private static final Set<String> ALLOWED_FILTERS = Set.of("query","category","room","brand","collection","material","color","sizeLabel","sort","page","size","minPrice","maxPrice","minWidth","maxWidth","minDepth","maxDepth","minHeight","maxHeight");
    private static final Set<String> SORTS = Set.of("newest","price_asc","price_desc","name");
    private final PublicCatalogRepository repository;
    private final InventoryPort inventory;
    private final CatalogCache cache;
    private final CatalogVectorSearch vectorSearch;

    public PublicCatalogService(PublicCatalogRepository repository, InventoryPort inventory, CatalogCache cache,
                                CatalogVectorSearch vectorSearch) {
        this.repository = repository;
        this.inventory = inventory;
        this.cache = cache;
        this.vectorSearch = vectorSearch;
    }

    public List<Category> categories() {
        return repository.findActiveCategories();
    }

    public Facets facets() {
        return cache.read("facets",Facets.class,()->new Facets(repository.findActiveCategories(),
            repository.findActiveRooms(),repository.findActiveBrands(),repository.findActiveMaterials(),repository.findActiveCollections(),
            repository.findActiveColors(),repository.findActiveSizes()));
    }

    public CatalogPage products(Map<String,String> filters) {
        // Canonical key includes every filter and pagination value; availability is always read live below.
        var normalized=new TreeMap<String,String>();
        filters.forEach((key,value)->normalized.put(key,value.trim()));
        validateFilters(normalized);
        int page=integer(normalized,"page",0),size=integer(normalized,"size",12);
        CatalogPage raw=cache.read("list:vector-v2:"+normalized,CatalogPage.class,()->{
            String searchQuery=normalized.getOrDefault("query","");
            if(!searchQuery.isEmpty() && repository.hasActiveExactSku(searchQuery))
                return repository.findProducts(normalized,page,size,null,searchQuery);
            var semanticIds=searchQuery.isEmpty()?List.<Long>of():vectorSearch.searchProducts(searchQuery,20);
            return semanticIds.isEmpty()?repository.findProducts(normalized,page,size):
                    repository.findProducts(normalized,page,size,semanticIds,null);
        });
        var quantities=inventory.availableQuantities(raw.items().stream().map(ProductCard::variantId).collect(Collectors.toSet()));
        return new CatalogPage(raw.items().stream().map(i->new ProductCard(i.id(),i.slug(),i.name(),i.shortDescription(),i.categoryName(),i.categorySlug(),i.variantId(),i.sku(),i.price(),i.compareAtPrice(),i.imageUrl(),quantities.getOrDefault(i.variantId(),0))).toList(),raw.page(),raw.size(),raw.totalElements(),raw.totalPages());
    }

    public ProductDetail product(String slug) {
        if(slug.length()>220) throw CommerceException.notFound("PRODUCT_NOT_FOUND","Không tìm thấy sản phẩm.");
        // Throwing inside the loader keeps "not found" out of the cache.
        var p=cache.read("detail:"+slug,ProductDetail.class,()->repository.findProduct(slug)
                .orElseThrow(()->CommerceException.notFound("PRODUCT_NOT_FOUND","Product not found.")));
        if(p.variants().isEmpty()) throw CommerceException.notFound("PRODUCT_NOT_FOUND","Sản phẩm chưa có SKU đang bán.");
        var quantities=inventory.availableQuantities(p.variants().stream().map(Variant::id).collect(Collectors.toSet()));
        var variants=p.variants().stream().map(v->new Variant(v.id(),v.sku(),v.name(),v.colorName(),v.colorHex(),v.sizeLabel(),v.widthMm(),v.depthMm(),v.heightMm(),v.weightKg(),v.price(),v.compareAtPrice(),v.leadTimeDays(),quantities.getOrDefault(v.id(),0),v.materials())).toList();
        return new ProductDetail(p.id(),p.slug(),p.name(),p.shortDescription(),p.description(),p.careInstructions(),p.categoryName(),p.categorySlug(),p.brandName(),p.warrantyMonths(),p.assemblyRequired(),p.images(),p.specifications(),variants);
    }

    private static int integer(Map<String,String> f,String key,int fallback) {
        try { return Integer.parseInt(f.getOrDefault(key,String.valueOf(fallback))); }
        catch (NumberFormatException e) { throw CommerceException.badRequest("INVALID_FILTER","Trang và kích thước trang phải là số nguyên."); }
    }

    private static void validateFilters(Map<String,String> f) {
        if(!ALLOWED_FILTERS.containsAll(f.keySet()) || f.getOrDefault("query","").length()>200) throw CommerceException.badRequest("INVALID_FILTER","Bộ lọc không được hỗ trợ hoặc từ khóa quá dài.");
        int page=integer(f,"page",0),size=integer(f,"size",12);
        if(page<0 || size<1 || size>100) throw CommerceException.badRequest("INVALID_PAGE","Trang không hợp lệ; tối đa 100 sản phẩm/trang.");
        for(var e:f.entrySet()) if(e.getValue().length()>220) throw CommerceException.badRequest("INVALID_FILTER","Bộ lọc quá dài.");
        for(String dimension:List.of("Price","Width","Depth","Height")) {
            BigDecimal min=decimal(f,"min"+dimension),max=decimal(f,"max"+dimension);
            if(min!=null && max!=null && min.compareTo(max)>0) throw CommerceException.badRequest("INVALID_FILTER","Khoảng lọc từ phải nhỏ hơn hoặc bằng đến.");
        }
        if(!SORTS.contains(f.getOrDefault("sort","newest"))) throw CommerceException.badRequest("INVALID_SORT","Cách sắp xếp không hợp lệ.");
    }

    private static BigDecimal decimal(Map<String,String> f,String key) {
        if(f.getOrDefault(key,"").isEmpty()) return null;
        try {
            var n=new BigDecimal(f.get(key));
            if(n.signum()<0 || n.scale()>2 || n.compareTo(new BigDecimal("9999999999999.99"))>0) throw new NumberFormatException();
            return n;
        } catch(NumberFormatException ex) { throw CommerceException.badRequest("INVALID_FILTER","Giá và số đo phải là số không âm, tối đa 2 chữ số thập phân."); }
    }
}
