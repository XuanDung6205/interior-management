package org.example.eshop.commerce.engagement;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

/** SQL for a customer's wishlist. */
@Repository
public class WishlistRepository {
    private final JdbcTemplate jdbc;

    public WishlistRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Saved products with cheapest active SKU price and total available stock, newest first. */
    public <T> List<T> findItems(long userId, RowMapper<T> mapper) {
        return jdbc.query("""
                SELECT w.product_id, p.name AS product_name, p.slug AS product_slug,
                       c.name AS category_name, (p.status = 'ACTIVE') AS active, w.created_at,
                       (SELECT pi.url FROM product_images pi
                        WHERE pi.product_id = p.id
                        ORDER BY pi.sort_order ASC, pi.id ASC LIMIT 1) AS image_url,
                       (SELECT pv.id FROM product_variants pv
                        WHERE pv.product_id = p.id AND pv.status = 'ACTIVE'
                        ORDER BY pv.price ASC, pv.id ASC LIMIT 1) AS default_variant_id,
                       (SELECT MIN(pv.price) FROM product_variants pv
                        WHERE pv.product_id = p.id AND pv.status = 'ACTIVE') AS min_price,
                       COALESCE((SELECT SUM(ib.available_quantity)
                                 FROM inventory_balances ib
                                 JOIN product_variants pv ON pv.id = ib.variant_id
                                 WHERE pv.product_id = p.id AND pv.status = 'ACTIVE'), 0) AS total_available
                FROM wishlist_items w
                JOIN products p ON p.id = w.product_id
                JOIN categories c ON c.id = p.category_id
                WHERE w.user_id = ?
                ORDER BY w.created_at DESC, w.product_id DESC
                """, mapper, userId);
    }

    public boolean isActiveProduct(long productId) {
        Integer found = jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE id = ? AND status = 'ACTIVE'", Integer.class, productId);
        return found != null && found > 0;
    }

    /** Adding the same product twice is harmless. */
    public void add(long userId, long productId, LocalDateTime now) {
        jdbc.update("INSERT IGNORE INTO wishlist_items(user_id, product_id, created_at) VALUES (?, ?, ?)", userId, productId, now);
    }

    public void remove(long userId, long productId) {
        jdbc.update("DELETE FROM wishlist_items WHERE user_id = ? AND product_id = ?", userId, productId);
    }
}
