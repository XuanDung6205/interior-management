package org.example.eshop.commerce.operations;

import org.example.eshop.commerce.order.OrderStore;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** SQL behind the operations screen: notification outbox health and orders that failed to expire. */
@Repository
public class OperationsRepository {
    private final OrderStore store;

    public OperationsRepository(OrderStore store) {
        this.store = store;
    }

    /** Keys state, count. */
    public List<Map<String,Object>> countNotificationsByState() {
        return store.rows("SELECT state,CAST(COUNT(*) AS SIGNED) AS count FROM commerce_notification_outbox GROUP BY state");
    }

    public List<Map<String,Object>> findOrdersWithFailedExpiry() {
        return store.rows("SELECT id AS orderId,order_number AS orderNumber,expiry_attempts AS attempts,expiry_retry_after AS retryAt FROM orders WHERE status='PENDING_CONFIRMATION' AND expiry_attempts>0 ORDER BY expiry_retry_after,id LIMIT 20");
    }

    public List<Map<String,Object>> findDeadNotifications() {
        return store.rows("SELECT e.id,e.order_id AS orderId,o.order_number AS orderNumber,e.notification_type AS type,e.attempts,e.last_error AS lastError,e.updated_at AS updatedAt FROM commerce_notification_outbox e JOIN orders o ON o.id=e.order_id WHERE e.state='DEAD' ORDER BY e.updated_at DESC,e.id DESC LIMIT 20");
    }

    public Optional<Long> findOrderIdOfNotification(long outboxId) {
        return store.jdbc().queryForList("SELECT order_id FROM commerce_notification_outbox WHERE id=?", Long.class, outboxId).stream().findFirst();
    }

    public String lockNotificationState(long outboxId) {
        return store.jdbc().queryForObject("SELECT state FROM commerce_notification_outbox WHERE id=? FOR UPDATE", String.class, outboxId);
    }

    public void requeueNotification(long outboxId, LocalDateTime now) {
        store.jdbc().update("UPDATE commerce_notification_outbox SET state='RETRY',attempts=0,next_attempt_at=?,last_error=NULL,updated_at=? WHERE id=?", now, now, outboxId);
    }
}
