package org.example.eshop.commerce.engagement;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** SQL for product reviews, their images and the delivered order lines a customer may review. */
@Repository
public class ReviewRepository {
    /** userId is null when the order has no owner account. */
    public record OrderItemCheck(long orderItemId, long orderId, long productId, Long userId, boolean delivered) {}

    private static final String REVIEW_SELECT = """
                SELECT r.id, r.order_id, r.order_item_id, r.product_id, p.name AS product_name,
                       COALESCE(u.full_name, u.username) AS author_name, r.rating, r.title, r.content,
                       r.status, r.staff_reply, COALESCE(rep.full_name, rep.username) AS replied_by_name,
                       r.replied_at, r.created_at
                FROM reviews r
                JOIN products p ON p.id = r.product_id
                JOIN users u ON u.id = r.user_id
                LEFT JOIN users rep ON rep.id = r.replied_by
                """;

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;

    public ReviewRepository(JdbcTemplate jdbc, NamedParameterJdbcTemplate namedJdbc) {
        this.jdbc = jdbc;
        this.namedJdbc = namedJdbc;
    }

    /** Raw columns cnt and avg_rating over approved reviews. */
    public Map<String,Object> findApprovedStats(long productId) {
        return jdbc.queryForMap("""
                SELECT COUNT(*) AS cnt, COALESCE(AVG(rating), 0) AS avg_rating
                FROM reviews
                WHERE product_id = ? AND status = 'APPROVED'
                """, productId);
    }

    public <T> List<T> findApproved(long productId, int size, long offset, RowMapper<T> mapper) {
        return jdbc.query(REVIEW_SELECT + " WHERE r.product_id = ? AND r.status = 'APPROVED' ORDER BY r.created_at DESC, r.id DESC LIMIT ? OFFSET ?",
                mapper, productId, size, offset);
    }

    /** The customer's own 50 newest reviews. */
    public <T> List<T> findByUser(long userId, RowMapper<T> mapper) {
        return jdbc.query(REVIEW_SELECT + " WHERE r.user_id = ? ORDER BY r.created_at DESC, r.id DESC LIMIT 50", mapper, userId);
    }

    public <T> List<T> findById(long reviewId, RowMapper<T> mapper) {
        return jdbc.query(REVIEW_SELECT + " WHERE r.id = ?", mapper, reviewId);
    }

    /** status and likePattern ('=' escapes) are optional filters. */
    public long countForModeration(String status, String likePattern) {
        var args = new ArrayList<Object>();
        String where = moderationFilter(status, likePattern, args);
        Long total = jdbc.queryForObject("""
                SELECT COUNT(*) FROM reviews r
                JOIN products p ON p.id = r.product_id
                JOIN users u ON u.id = r.user_id
                """ + where, Long.class, args.toArray());
        return total == null ? 0 : total;
    }

    public <T> List<T> findForModeration(String status, String likePattern, int size, long offset, RowMapper<T> mapper) {
        var args = new ArrayList<Object>();
        String where = moderationFilter(status, likePattern, args);
        args.add(size);
        args.add(offset);
        return jdbc.query(REVIEW_SELECT + where + " ORDER BY r.created_at DESC, r.id DESC LIMIT ? OFFSET ?", mapper, args.toArray());
    }

    private static String moderationFilter(String status, String likePattern, List<Object> args) {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (status != null) {
            where.append(" AND r.status = ?");
            args.add(status);
        }
        if (likePattern != null) {
            where.append(" AND (LOWER(p.name) LIKE ? ESCAPE '=' OR LOWER(r.content) LIKE ? ESCAPE '=' OR LOWER(COALESCE(u.full_name, u.username)) LIKE ? ESCAPE '=')");
            args.add(likePattern);
            args.add(likePattern);
            args.add(likePattern);
        }
        return where.toString();
    }

    /** Delivered (at or before now) order lines of this user that have no review yet. */
    public <T> List<T> findEligibleItems(long userId, LocalDateTime now, RowMapper<T> mapper) {
        return jdbc.query("""
                SELECT o.id AS order_id, o.order_number, oi.id AS order_item_id, oi.product_id,
                       oi.product_name, oi.variant_name, oi.image_url, o.placed_at
                FROM order_items oi
                JOIN orders o ON o.id = oi.order_id
                WHERE o.user_id = ?
                  AND EXISTS (SELECT 1 FROM shipment_items si
                              JOIN shipments s ON s.id = si.shipment_id AND s.order_id = si.order_id
                              WHERE si.order_item_id = oi.id AND si.order_id = o.id AND si.quantity > 0
                                AND s.status = 'DELIVERED' AND s.delivered_at IS NOT NULL
                                AND s.delivered_at <= ?)
                  AND NOT EXISTS (SELECT 1 FROM reviews r WHERE r.order_item_id = oi.id)
                ORDER BY o.placed_at DESC, oi.id DESC
                LIMIT 50
                """, mapper, userId, now);
    }

    public List<OrderItemCheck> findOrderItemForReview(long orderItemId, LocalDateTime now) {
        return jdbc.query("""
                SELECT oi.id, oi.order_id, oi.product_id, o.user_id,
                       EXISTS (SELECT 1 FROM shipment_items si
                               JOIN shipments s ON s.id = si.shipment_id AND s.order_id = si.order_id
                               WHERE si.order_item_id = oi.id AND si.order_id = o.id AND si.quantity > 0
                                 AND s.status = 'DELIVERED' AND s.delivered_at IS NOT NULL
                                 AND s.delivered_at <= ?) AS delivered
                FROM order_items oi
                JOIN orders o ON o.id = oi.order_id
                WHERE oi.id = ?
                """, (rs, row) -> new OrderItemCheck(
                rs.getLong("id"), rs.getLong("order_id"), rs.getLong("product_id"),
                rs.getObject("user_id") == null ? null : rs.getLong("user_id"),
                rs.getBoolean("delivered")), now, orderItemId);
    }

    /** New reviews wait for moderation. Throws DataIntegrityViolationException when the line was already reviewed. */
    public long insertReview(long userId, OrderItemCheck item, int rating, String title, String content, LocalDateTime now) {
        var keyHolder = new GeneratedKeyHolder();
        jdbc.update(conn -> {
            var ps = conn.prepareStatement("""
                    INSERT INTO reviews(user_id, order_item_id, order_id, product_id,
                                        rating, title, content, status, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING', ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, userId);
            ps.setLong(2, item.orderItemId());
            ps.setLong(3, item.orderId());
            ps.setLong(4, item.productId());
            ps.setInt(5, rating);
            ps.setString(6, title);
            ps.setString(7, content);
            ps.setObject(8, now);
            ps.setObject(9, now);
            return ps;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    public void insertImage(long reviewId, String url, String altText, int sortOrder) {
        jdbc.update("INSERT INTO review_images(review_id, url, alt_text, sort_order) VALUES (?, ?, ?, ?)", reviewId, url, altText, sortOrder);
    }

    /** Images of several reviews in one query, so listing reviews does not cause N+1 queries. */
    public void forEachImage(List<Long> reviewIds, RowCallbackHandler handler) {
        namedJdbc.query("""
                SELECT id, review_id, url, alt_text, sort_order
                FROM review_images
                WHERE review_id IN (:ids)
                ORDER BY sort_order ASC, id ASC
                """, Map.of("ids", reviewIds), handler);
    }

    public void updateStatusWithReply(long reviewId, String status, String reply, long staffId, LocalDateTime now) {
        jdbc.update("""
                UPDATE reviews
                SET status = ?, staff_reply = ?, replied_by = ?, replied_at = ?, updated_at = ?
                WHERE id = ?
                """, status, reply, staffId, now, now, reviewId);
    }

    public void updateStatus(long reviewId, String status, LocalDateTime now) {
        jdbc.update("UPDATE reviews SET status = ?, updated_at = ? WHERE id = ?", status, now, reviewId);
    }
}
