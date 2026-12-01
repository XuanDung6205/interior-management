package org.example.eshop.commerce.notification;

import org.example.eshop.commerce.order.OrderStore;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** SQL for a user's notification inbox. Every query is limited to the recipient. */
@Repository
public class NotificationRepository {
    private final OrderStore store;

    public NotificationRepository(OrderStore store) {
        this.store = store;
    }

    public long count(long userId, boolean unreadOnly) {
        return store.jdbc().queryForObject("SELECT COUNT(*) FROM commerce_notifications n" + filter(unreadOnly), Long.class, userId);
    }

    public List<Map<String,Object>> find(long userId, boolean unreadOnly, int size, long offset) {
        return store.rows("SELECT n.id,n.order_id AS orderId,o.order_number AS orderNumber,n.notification_type AS type,n.title,n.body,n.created_at AS createdAt,n.read_at AS readAt FROM commerce_notifications n JOIN orders o ON o.id=n.order_id"
                + filter(unreadOnly) + " ORDER BY n.created_at DESC,n.id DESC LIMIT ? OFFSET ?", userId, size, offset);
    }

    private static String filter(boolean unreadOnly) {
        return " WHERE n.recipient_user_id=?" + (unreadOnly ? " AND n.read_at IS NULL" : "");
    }

    public long countUnread(long userId) {
        return store.jdbc().queryForObject("SELECT COUNT(*) FROM commerce_notifications WHERE recipient_user_id=? AND read_at IS NULL", Long.class, userId);
    }

    /** Keeps the first read time. */
    public void markRead(long id, long userId, LocalDateTime now) {
        store.jdbc().update("UPDATE commerce_notifications SET read_at=COALESCE(read_at,?) WHERE id=? AND recipient_user_id=?", now, id, userId);
    }

    /** Keys id, readAt; empty when the notification is not the user's. */
    public List<Map<String,Object>> findReadState(long id, long userId) {
        return store.rows("SELECT id,read_at AS readAt FROM commerce_notifications WHERE id=? AND recipient_user_id=?", id, userId);
    }
}
