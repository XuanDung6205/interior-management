package org.example.eshop.commerce.catalog;

import org.example.eshop.commerce.catalog.PublicCatalogResponses.*;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * SQL for the public catalog. Filters arrive already validated by {@link PublicCatalogService};
 * stock is not read here (the service adds live availability).
 */
@Repository
public class PublicCatalogRepository {
    private static final String CARD_SELECT = "SELECT p.id,p.slug,p.name,p.short_description,c.name AS category_name,c.slug AS category_slug,v.id AS variant_id,v.sku,v.price,v.compare_at_price," +
            "(SELECT i.url FROM product_images i WHERE i.product_id=p.id AND (i.variant_id=v.id OR i.variant_id IS NULL) ORDER BY CASE WHEN i.variant_id=v.id THEN 0 ELSE 1 END,i.sort_order,i.id LIMIT 1) AS image_url";
    private final NamedParameterJdbcTemplate jdbc;

    public PublicCatalogRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static String money(BigDecimal amount) { return amount == null ? null : amount.setScale(2).toPlainString(); }

    public List<Category> findActiveCategories() {
        return jdbc.query("SELECT id,name,slug,parent_id FROM categories WHERE is_active=1 ORDER BY sort_order,name", Map.of(),
            (rs,n)->new Category(rs.getLong("id"),rs.getString("name"),rs.getString("slug"),rs.getObject("parent_id",Long.class)));
    }

    public List<Map<String,Object>> findActiveRooms() { return options("rooms"); }
    public List<Map<String,Object>> findActiveBrands() { return options("brands"); }
    public List<Map<String,Object>> findActiveMaterials() { return options("materials"); }
    public List<Map<String,Object>> findActiveCollections() { return options("collections"); }

    /** Table names come only from the four methods above, never from a request. */
    private List<Map<String,Object>> options(String table) {
        return jdbc.queryForList("SELECT id,name,slug,description FROM "+table+" WHERE is_active=1 ORDER BY name",Map.of());
    }

    public List<String> findActiveColors() {
        return jdbc.queryForList("SELECT DISTINCT v.color_name FROM product_variants v JOIN products p ON p.id=v.product_id JOIN categories c ON c.id=p.category_id WHERE v.status='ACTIVE' AND p.status='ACTIVE' AND c.is_active=1 AND v.color_name IS NOT NULL AND v.color_name<>'' ORDER BY v.color_name",Map.of(),String.class);
    }

    public List<String> findActiveSizes() {
        return jdbc.queryForList("SELECT DISTINCT v.size_label FROM product_variants v JOIN products p ON p.id=v.product_id JOIN categories c ON c.id=p.category_id WHERE v.status='ACTIVE' AND p.status='ACTIVE' AND c.is_active=1 AND v.size_label IS NOT NULL AND v.size_label<>'' ORDER BY v.size_label",Map.of(),String.class);
    }

    public boolean hasActiveExactSku(String sku) {
        Long count=jdbc.queryForObject("""
                SELECT COUNT(*) FROM product_variants v
                JOIN products p ON p.id=v.product_id
                JOIN categories c ON c.id=p.category_id
                WHERE v.sku=:sku AND v.status='ACTIVE' AND p.status='ACTIVE' AND c.is_active=1
                """,Map.of("sku",sku),Long.class);
        return count!=null && count>0;
    }

    /** One card per product, showing its cheapest SKU that matches every filter. availableQuantity is 0 here. */
    public CatalogPage findProducts(Map<String,String> f, int page, int size) {
        return findProducts(f,page,size,null,null);
    }

    /**
     * Semantic IDs constrain the product set and retain vector rank for default ordering.
     * exactSku constrains both the product and displayed variant to the exact active SKU.
     */
    public CatalogPage findProducts(Map<String,String> f, int page, int size, List<Long> semanticIds, String exactSku) {
        var args=new MapSqlParameterSource().addValue("size",size).addValue("offset",(long)page*size);
        StringBuilder sku=new StringBuilder("v2.product_id=p.id AND v2.status='ACTIVE'");
        String query=f.getOrDefault("query","");
        args.addValue("query",query).addValue("pattern","%"+query.replace("=","==").replace("%","=%").replace("_","=_")+"%");
        if(exactSku!=null) {
            sku.append(" AND v2.sku=:exactSku");
            args.addValue("exactSku",exactSku);
        } else if(semanticIds==null) {
            sku.append(" AND (:query='' OR p.name LIKE :pattern ESCAPE '=' OR p.short_description LIKE :pattern ESCAPE '=' OR v2.sku LIKE :pattern ESCAPE '=')");
        }
        for(String dimension:List.of("Price","Width","Depth","Height")) {
            String col=dimension.equals("Price")?"price":dimension.toLowerCase()+"_mm";
            for(String bound:List.of("min","max")) {
                String value=f.getOrDefault(bound+dimension,"");
                if(!value.isEmpty()) { sku.append(" AND v2.").append(col).append(bound.equals("min")?">=:":"<=:").append(bound+dimension); args.addValue(bound+dimension,new BigDecimal(value)); }
            }
        }
        for(String key:List.of("color","sizeLabel")) if(!f.getOrDefault(key,"").isEmpty()) {
            sku.append(" AND v2.").append(key.equals("color")?"color_name":"size_label").append("=:").append(key); args.addValue(key,f.get(key));
        }
        if(!f.getOrDefault("material","").isEmpty()) {
            sku.append(" AND EXISTS(SELECT 1 FROM variant_materials vm JOIN materials m ON m.id=vm.material_id WHERE vm.variant_id=v2.id AND m.is_active=1 AND m.slug=:material)"); args.addValue("material",f.get("material"));
        }
        StringBuilder where=new StringBuilder(" WHERE p.status='ACTIVE' AND c.is_active=1");
        if(semanticIds!=null) {
            where.append(" AND p.id IN (:semanticIds)");
            args.addValue("semanticIds",semanticIds);
        }
        String cte="WITH RECURSIVE allowed_categories AS (SELECT id FROM categories WHERE slug=:category AND is_active=1 UNION ALL SELECT c.id FROM categories c JOIN allowed_categories ac ON c.parent_id=ac.id WHERE c.is_active=1) ";
        String category=f.getOrDefault("category","");
        if(!category.isEmpty()) { where.append(" AND p.category_id IN(SELECT id FROM allowed_categories)"); args.addValue("category",category); } else cte="";
        for(String key:List.of("room","collection")) if(!f.getOrDefault(key,"").isEmpty()) {
            String table=key.equals("room")?"rooms":"collections",link=key.equals("room")?"product_rooms":"collection_products",fk=key.equals("room")?"room_id":"collection_id";
            where.append(" AND EXISTS(SELECT 1 FROM "+link+" l JOIN "+table+" t ON t.id=l."+fk+" WHERE l.product_id=p.id AND t.is_active=1 AND (t.slug=:"+key+" OR t.slug=CONCAT('demo-',:"+key+")))"); args.addValue(key,f.get(key));
        }
        if(!f.getOrDefault("brand","").isEmpty()) { where.append(" AND EXISTS(SELECT 1 FROM brands b WHERE b.id=p.brand_id AND b.is_active=1 AND b.slug=:brand)"); args.addValue("brand",f.get("brand")); }
        String order=semanticIds!=null && !f.containsKey("sort") ? "FIELD(p.id,:semanticIds)" :
                switch(f.getOrDefault("sort","newest")) { case "price_asc"->"v.price,p.id DESC";case "price_desc"->"v.price DESC,p.id DESC";case "name"->"p.name,p.id DESC";default->"p.id DESC"; };
        // Select the cheapest matching SKU, so displayed price and all filters describe the same SKU.
        String from=" FROM products p JOIN categories c ON c.id=p.category_id JOIN product_variants v ON v.id=(SELECT v2.id FROM product_variants v2 WHERE "+sku+" ORDER BY v2.price,v2.id LIMIT 1)";
        long count=jdbc.queryForObject(cte+"SELECT COUNT(*)"+from+where,args,Long.class);
        var rows=jdbc.query(cte+CARD_SELECT+from+where+" ORDER BY "+order+" LIMIT :size OFFSET :offset",args,
            (rs,n)->new ProductCard(rs.getLong("id"),rs.getString("slug"),rs.getString("name"),rs.getString("short_description"),rs.getString("category_name"),rs.getString("category_slug"),rs.getLong("variant_id"),rs.getString("sku"),money(rs.getBigDecimal("price")),money(rs.getBigDecimal("compare_at_price")),rs.getString("image_url"),0));
        return new CatalogPage(rows,page,size,count,(int)((count+size-1)/size));
    }

    /** Active product with its images, specifications and active SKUs; availableQuantity is 0 here. */
    public Optional<ProductDetail> findProduct(String slug) {
        var products = jdbc.query("SELECT p.id,p.slug,p.name,p.short_description,p.description,p.care_instructions,p.warranty_months,p.assembly_required,c.name AS category_name,c.slug AS category_slug,b.name AS brand_name FROM products p JOIN categories c ON c.id=p.category_id LEFT JOIN brands b ON b.id=p.brand_id WHERE p.slug=:slug AND p.status='ACTIVE' AND c.is_active=1", Map.of("slug", slug),
                (rs, row) -> new ProductDetail(rs.getLong("id"), rs.getString("slug"), rs.getString("name"),
                        rs.getString("short_description"), rs.getString("description"), rs.getString("care_instructions"),
                        rs.getString("category_name"), rs.getString("category_slug"), rs.getString("brand_name"),
                        rs.getInt("warranty_months"), rs.getBoolean("assembly_required"), List.of(), List.of(), List.of()));
        if (products.isEmpty()) return Optional.empty();
        var p = products.get(0);
        var args = Map.of("id", p.id());
        var images = jdbc.query("SELECT i.url,i.alt_text,i.variant_id FROM product_images i WHERE i.product_id=:id AND (i.variant_id IS NULL OR EXISTS(SELECT 1 FROM product_variants v WHERE v.id=i.variant_id AND v.status='ACTIVE')) ORDER BY i.sort_order,i.id", args,
                (rs, row) -> new ProductImage(rs.getString("url"), rs.getString("alt_text"), rs.getObject("variant_id",Long.class)));
        var specs = jdbc.query("SELECT name,value,unit FROM product_specifications WHERE product_id=:id ORDER BY sort_order,id", args,
                (rs, row) -> new Specification(rs.getString("name"), rs.getString("value"), rs.getString("unit")));
        var rows = jdbc.query("SELECT id,sku,name,color_name,color_hex,size_label,width_mm,depth_mm,height_mm,weight_kg,price,compare_at_price,lead_time_days FROM product_variants WHERE product_id=:id AND status='ACTIVE' ORDER BY id", args,
                (rs, row) -> new Variant(rs.getLong("id"), rs.getString("sku"), rs.getString("name"),
                        rs.getString("color_name"), rs.getString("color_hex"), rs.getString("size_label"),
                        rs.getBigDecimal("width_mm"), rs.getBigDecimal("depth_mm"), rs.getBigDecimal("height_mm"),
                        rs.getBigDecimal("weight_kg"), money(rs.getBigDecimal("price")),
                        money(rs.getBigDecimal("compare_at_price")), rs.getInt("lead_time_days"), 0, List.of()));
        Map<Long, List<String>> materials = new HashMap<>();
        var materialRows = jdbc.query("SELECT vm.variant_id,m.name FROM variant_materials vm JOIN materials m ON m.id=vm.material_id JOIN product_variants v ON v.id=vm.variant_id WHERE v.product_id=:id AND m.is_active=1 ORDER BY m.name", args,
                (rs, row) -> Map.entry(rs.getLong("variant_id"), rs.getString("name")));
        materialRows.forEach(entry -> materials.computeIfAbsent(entry.getKey(), ignored -> new ArrayList<>()).add(entry.getValue()));
        var variants = rows.stream().map(v -> new Variant(v.id(), v.sku(), v.name(), v.colorName(), v.colorHex(),
                v.sizeLabel(), v.widthMm(), v.depthMm(), v.heightMm(), v.weightKg(), v.price(), v.compareAtPrice(),
                v.leadTimeDays(), 0, materials.getOrDefault(v.id(), List.of()))).toList();
        return Optional.of(new ProductDetail(p.id(), p.slug(), p.name(), p.shortDescription(), p.description(), p.careInstructions(),
                p.categoryName(), p.categorySlug(), p.brandName(), p.warrantyMonths(), p.assemblyRequired(), images,
                specs, variants));
    }
}
