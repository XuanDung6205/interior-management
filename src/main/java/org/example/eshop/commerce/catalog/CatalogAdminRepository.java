package org.example.eshop.commerce.catalog;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.SimpleJdbcInsert;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * SQL for catalog administration: taxonomies (categories, rooms, brands, materials, collections),
 * products, SKUs and their links. Table names passed in come only from the service's fixed
 * constants, never from a request. Rows come back with raw column names (snake_case).
 */
@Repository
public class CatalogAdminRepository {
    private static final Set<String> TABLES = Set.of("categories", "rooms", "brands", "materials", "collections", "products", "product_variants");
    private final JdbcTemplate jdbc;

    public CatalogAdminRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static String table(String name) {
        if (!TABLES.contains(name)) throw new IllegalArgumentException("Unexpected catalog table");
        return name;
    }

    // ---- Generic writes for the catalog tables

    /** Inserts the column values and returns the generated id. */
    public long insert(String table, Map<String,Object> values) {
        return new SimpleJdbcInsert(jdbc).withTableName(table(table)).usingColumns(values.keySet().toArray(String[]::new))
                .usingGeneratedKeyColumns("id").executeAndReturnKey(values).longValue();
    }

    public void update(String table, long id, Map<String,Object> values) {
        var assignments = new ArrayList<String>(); var args = new ArrayList<Object>();
        values.forEach((key, value) -> { assignments.add(key + "=?"); args.add(value); }); args.add(id);
        jdbc.update("UPDATE " + table(table) + " SET " + String.join(",", assignments) + " WHERE id=?", args.toArray());
    }

    public void insertAudit(Long actorId, String action, String entityType, long entityId, String afterData) {
        jdbc.update("INSERT INTO audit_logs(actor_user_id,action,entity_type,entity_id,after_data) VALUES(?,?,?,?,?)",
                actorId, action, entityType, String.valueOf(entityId), afterData);
    }

    // ---- Taxonomies

    public List<Map<String,Object>> findTaxonomies(String kind) {
        return jdbc.queryForList("SELECT * FROM " + table(kind) + " ORDER BY name,id");
    }

    public Map<String,Object> findTaxonomy(String kind, long id) {
        return jdbc.queryForMap("SELECT * FROM " + table(kind) + " WHERE id=?", id);
    }

    public boolean exists(String kind, long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table(kind) + " WHERE id=?", Integer.class, id) != 0;
    }

    /**
     * Locks every category row (id, parent_id, is_active). Tree edits are serialized so two
     * concurrent parent changes cannot form a cycle.
     */
    public List<Map<String,Object>> lockCategoryTree() {
        return jdbc.queryForList("SELECT id,parent_id,is_active FROM categories ORDER BY id FOR UPDATE");
    }

    public void hideCategories(Collection<Long> ids) {
        jdbc.batchUpdate("UPDATE categories SET is_active=0 WHERE id=?", ids.stream().map(i -> new Object[]{i}).toList());
    }

    /** Locks a referenced row; key is_active. Empty when the id does not exist. */
    public List<Map<String,Object>> lockReference(String table, long id) {
        return jdbc.queryForList("SELECT is_active FROM " + table(table) + " WHERE id=? FOR UPDATE", id);
    }

    // ---- Products

    private static final String PRODUCT_SEARCH = " WHERE p.name LIKE ? ESCAPE '=' OR p.slug LIKE ? ESCAPE '=' OR EXISTS(SELECT 1 FROM product_variants v WHERE v.product_id=p.id AND v.sku LIKE ? ESCAPE '=')";

    /** pattern is an escaped LIKE pattern ('=' is the escape character). */
    public long countProducts(String pattern) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM products p" + PRODUCT_SEARCH, Long.class, pattern, pattern, pattern);
    }

    public List<Map<String,Object>> findProducts(String pattern, int size, long offset) {
        return jdbc.queryForList("SELECT p.id,p.name,p.slug,p.status,p.version,c.name AS categoryName FROM products p JOIN categories c ON c.id=p.category_id"
                + PRODUCT_SEARCH + " ORDER BY p.id DESC LIMIT ? OFFSET ?", pattern, pattern, pattern, size, offset);
    }

    public List<Map<String,Object>> findProductRow(long id) {
        return jdbc.queryForList("SELECT * FROM products WHERE id=?", id);
    }

    public List<Long> findRoomIds(long productId) {
        return jdbc.queryForList("SELECT room_id FROM product_rooms WHERE product_id=? ORDER BY room_id", Long.class, productId);
    }

    public List<Long> findCollectionIds(long productId) {
        return jdbc.queryForList("SELECT collection_id FROM collection_products WHERE product_id=? ORDER BY collection_id", Long.class, productId);
    }

    /** Material ids per variant of the product (may repeat when one material covers several parts). */
    public Map<Long,List<Long>> findVariantMaterials(long productId) {
        var materials = new HashMap<Long,List<Long>>();
        jdbc.query("SELECT vm.variant_id,vm.material_id FROM variant_materials vm JOIN product_variants v ON v.id=vm.variant_id WHERE v.product_id=?",
                rs -> { materials.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getLong(2)); }, productId);
        return materials;
    }

    public List<Map<String,Object>> findVariants(long productId) {
        return jdbc.queryForList("SELECT * FROM product_variants WHERE product_id=? ORDER BY id", productId);
    }

    public List<Map<String,Object>> findImages(long productId) {
        return jdbc.queryForList("SELECT * FROM product_images WHERE product_id=? ORDER BY sort_order,id", productId);
    }

    public List<Map<String,Object>> findSpecifications(long productId) {
        return jdbc.queryForList("SELECT * FROM product_specifications WHERE product_id=? ORDER BY sort_order,id", productId);
    }

    /** Locks the product row; empty when it does not exist. */
    public List<Long> lockProductVersion(long productId) {
        return jdbc.queryForList("SELECT version FROM products WHERE id=? FOR UPDATE", Long.class, productId);
    }

    public List<Long> lockVariantIds(long productId) {
        return jdbc.queryForList("SELECT id FROM product_variants WHERE product_id=? ORDER BY id FOR UPDATE", Long.class, productId);
    }

    /** Removes materials no longer listed and adds new ones, keeping component names/notes of unchanged links. */
    public void replaceVariantMaterials(long variantId, Set<Long> materialIds) {
        for (long existing : jdbc.queryForList("SELECT DISTINCT material_id FROM variant_materials WHERE variant_id=?", Long.class, variantId))
            if (!materialIds.contains(existing)) jdbc.update("DELETE FROM variant_materials WHERE variant_id=? AND material_id=?", variantId, existing);
        for (long material : materialIds)
            jdbc.update("INSERT IGNORE INTO variant_materials(variant_id,material_id) SELECT ?,? WHERE NOT EXISTS(SELECT 1 FROM variant_materials WHERE variant_id=? AND material_id=?)",
                    variantId, material, variantId, material);
    }

    /** SKUs with order history are never deleted, only stopped. */
    public void deactivateVariant(long variantId) {
        jdbc.update("UPDATE product_variants SET status='INACTIVE' WHERE id=?", variantId);
    }

    public void replaceRooms(long productId, Set<Long> roomIds) {
        jdbc.update("DELETE FROM product_rooms WHERE product_id=?", productId);
        for (long room : roomIds) jdbc.update("INSERT INTO product_rooms(product_id,room_id) VALUES(?,?)", productId, room);
    }

    public void replaceCollections(long productId, Set<Long> collectionIds) {
        jdbc.update("DELETE FROM collection_products WHERE product_id=?", productId);
        for (long collection : collectionIds) jdbc.update("INSERT INTO collection_products(collection_id,product_id) VALUES(?,?)", collection, productId);
    }

    public void replaceImages(long productId, List<CatalogRequests.Image> images) {
        jdbc.update("DELETE FROM product_images WHERE product_id=?", productId);
        for (var image : images) jdbc.update("INSERT INTO product_images(product_id,variant_id,url,alt_text,sort_order) VALUES(?,?,?,?,?)",
                productId, image.variantId(), image.url(), image.altText(), image.sortOrder());
    }

    public void replaceSpecifications(long productId, List<CatalogRequests.Specification> specifications) {
        jdbc.update("DELETE FROM product_specifications WHERE product_id=?", productId);
        for (var spec : specifications) jdbc.update("INSERT INTO product_specifications(product_id,name,value,unit,sort_order) VALUES(?,?,?,?,?)",
                productId, spec.name().trim(), spec.value(), spec.unit(), spec.sortOrder());
    }

    /** Durable catalog-change event in the caller's transaction; the vector worker picks it up. */
    public void queueReindex(long productId, Long requestedBy) {
        jdbc.update("INSERT INTO commerce_vector_reindex_outbox(product_id,action,state,next_attempt_at,requested_by) VALUES(?,'UPSERT','PENDING',UTC_TIMESTAMP(6),?)", productId, requestedBy);
    }
}
