package org.example.eshop.commerce.ai;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * SQL for product recommendations: active, in-stock products by category, keyword or id, and the
 * visitor's recent tracking events. The caller supplies the row mapper that adds its reason text.
 */
@Repository
public class RecommendationRepository {
    public record CategoryRef(long id, String name, String slug) {}

    private static final String PRODUCT_SELECT = """
            SELECT p.id AS product_id, p.name AS product_name, p.slug AS product_slug,
                   c.id AS category_id, c.name AS category_name, c.slug AS category_slug,
                   (SELECT pi.url FROM product_images pi
                    WHERE pi.product_id = p.id
                    ORDER BY pi.sort_order ASC, pi.id ASC LIMIT 1) AS image_url,
                   (SELECT pv.id FROM product_variants pv
                    JOIN inventory_balances ib ON ib.variant_id = pv.id
                    JOIN warehouses w ON w.id = ib.warehouse_id AND w.is_active = 1
                    WHERE pv.product_id = p.id AND pv.status = 'ACTIVE' AND ib.available_quantity > 0
                    ORDER BY pv.price ASC, pv.id ASC LIMIT 1) AS default_variant_id,
                   (SELECT MIN(pv.price) FROM product_variants pv
                    WHERE pv.product_id = p.id AND pv.status = 'ACTIVE') AS min_price,
                   COALESCE((SELECT SUM(ib.available_quantity)
                             FROM inventory_balances ib
                             JOIN warehouses w ON w.id = ib.warehouse_id AND w.is_active = 1
                             JOIN product_variants pv ON pv.id = ib.variant_id
                             WHERE pv.product_id = p.id AND pv.status = 'ACTIVE'), 0) AS total_available
            FROM products p
            JOIN categories c ON c.id = p.category_id
            WHERE p.status = 'ACTIVE'
              AND EXISTS (SELECT 1 FROM product_variants pv
                          JOIN inventory_balances ib ON ib.variant_id = pv.id
                          JOIN warehouses w ON w.id = ib.warehouse_id AND w.is_active = 1
                          WHERE pv.product_id = p.id AND pv.status = 'ACTIVE' AND ib.available_quantity > 0)
            """;

    private final JdbcTemplate jdbc;

    public RecommendationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Name and short description of an active product, at most 1000 characters. */
    public List<String> findDescription(long productId) {
        return jdbc.queryForList("SELECT LEFT(CONCAT_WS(' ',name,short_description),1000) FROM products WHERE id=? AND status='ACTIVE'", String.class, productId);
    }

    public <T> List<T> findProduct(long productId, RowMapper<T> mapper) {
        return jdbc.query(PRODUCT_SELECT + " AND p.id=?", mapper, productId);
    }

    public <T> List<T> findInCategoryExcept(long categoryId, long productId, int limit, RowMapper<T> mapper) {
        return jdbc.query(PRODUCT_SELECT + " AND p.category_id = ? AND p.id <> ? ORDER BY p.id DESC LIMIT ?", mapper, categoryId, productId, limit);
    }

    public <T> List<T> findNewest(int limit, RowMapper<T> mapper) {
        return jdbc.query(PRODUCT_SELECT + " ORDER BY p.id DESC LIMIT ?", mapper, limit);
    }

    /** like is an escaped LIKE pattern ('=' is the escape character), matched on name and short description. */
    public <T> List<T> findByKeyword(String like, int limit, RowMapper<T> mapper) {
        return jdbc.query(PRODUCT_SELECT + " AND (LOWER(p.name) LIKE ? ESCAPE '=' OR LOWER(COALESCE(p.short_description, '')) LIKE ? ESCAPE '=') ORDER BY p.id DESC LIMIT ?",
                mapper, like, like, limit);
    }

    public <T> List<T> findInCategory(long categoryId, int limit, RowMapper<T> mapper) {
        return jdbc.query(PRODUCT_SELECT + " AND p.category_id = ? ORDER BY p.id DESC LIMIT ?", mapper, categoryId, limit);
    }

    /** Two products from other categories whose slug or name contains the keyword (e.g. sofa -> coffee table). */
    public <T> List<T> findComplements(long categoryId, String like, RowMapper<T> mapper) {
        return jdbc.query(PRODUCT_SELECT + " AND p.category_id <> ? AND (LOWER(c.slug) LIKE ? OR LOWER(c.name) LIKE ?) ORDER BY p.id DESC LIMIT 2",
                mapper, categoryId, like, like);
    }

    public List<CategoryRef> findCategoryOf(long productId) {
        return jdbc.query("""
                SELECT c.id, c.name, c.slug
                FROM products p
                JOIN categories c ON c.id = p.category_id
                WHERE p.id = ?
                """, (rs, row) -> new CategoryRef(rs.getLong("id"), rs.getString("name"), rs.getString("slug")), productId);
    }

    /** Last 100 tracking events since the given time for this user and/or session (at least one is set). */
    public List<Map<String,Object>> findRecentEvents(LocalDateTime since, Long userId, String sessionId) {
        StringBuilder sql = new StringBuilder("""
                SELECT event_type, product_id, category_id, keyword
                FROM tracking_events
                WHERE occurred_at >= ? AND (
                """);
        var args = new ArrayList<Object>();
        args.add(since);
        if (userId != null && sessionId != null) {
            sql.append("user_id = ? OR session_id = ?");
            args.add(userId);
            args.add(sessionId);
        } else if (userId != null) {
            sql.append("user_id = ?");
            args.add(userId);
        } else {
            sql.append("session_id = ?");
            args.add(sessionId);
        }
        sql.append(") ORDER BY occurred_at DESC LIMIT 100");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }
}
