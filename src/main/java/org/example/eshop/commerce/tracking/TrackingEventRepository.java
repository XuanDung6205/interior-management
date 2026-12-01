package org.example.eshop.commerce.tracking;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;

/** SQL for behaviour-tracking events. */
@Repository
public class TrackingEventRepository {
    private final JdbcTemplate jdbc;

    public TrackingEventRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** An event reported by the browser; userId comes from the server session. */
    public void insertBrowserEvent(String eventType, String sessionId, Long userId, Long productId, Long variantId, Long categoryId,
                                   String keyword, Long resultCount, Integer quantity, String pagePath,
                                   LocalDateTime occurredAt, LocalDateTime receivedAt) {
        jdbc.update("""
                INSERT INTO tracking_events(
                    event_type, session_id, user_id, product_id, variant_id,
                    category_id, keyword, result_count, quantity, page_path,
                    occurred_at, received_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                eventType, sessionId, userId, productId, variantId, categoryId, keyword, resultCount, quantity, pagePath, occurredAt, receivedAt);
    }

    /** An event the server itself confirms, such as ORDER_PLACED. */
    public void insertServerEvent(String eventType, String sessionId, Long userId, Long productId, Long variantId, Long orderId,
                                  Integer quantity, LocalDateTime now) {
        jdbc.update("""
                    INSERT INTO tracking_events(
                        event_type, session_id, user_id, product_id, variant_id,
                        order_id, quantity, occurred_at, received_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                eventType, sessionId, userId, productId, variantId, orderId, quantity, now, now);
    }
}
