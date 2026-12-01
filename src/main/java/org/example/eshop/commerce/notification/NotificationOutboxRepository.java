package org.example.eshop.commerce.notification;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

/** SQL for delivering queued notifications. Methods named lock* must run inside the caller's transaction. */
@Repository
public class NotificationOutboxRepository {
    private final JdbcTemplate db;

    public NotificationOutboxRepository(JdbcTemplate db) {
        this.db = db;
    }

    /** Up to 100 pending or retryable events that are due, oldest first. */
    public List<Long> findDueIds(LocalDateTime now) {
        return db.queryForList("SELECT id FROM commerce_notification_outbox WHERE state IN ('PENDING','RETRY') AND next_attempt_at<=? ORDER BY next_attempt_at,id LIMIT 100", Long.class, now);
    }

    /** Locks the event; false when it is no longer due. */
    public boolean lockDue(long id, LocalDateTime now) {
        return !db.queryForList("SELECT id FROM commerce_notification_outbox WHERE id=? AND state IN ('PENDING','RETRY') AND next_attempt_at<=? FOR UPDATE", Long.class, id, now).isEmpty();
    }

    /** Copies the queued event into the recipient's inbox. */
    public void deliverToInbox(long id, LocalDateTime now) {
        db.update("""
            INSERT INTO commerce_notifications(outbox_id,recipient_user_id,order_id,notification_type,title,body,created_at)
            SELECT id,recipient_user_id,order_id,notification_type,title,body,? FROM commerce_notification_outbox WHERE id=?
            """, now, id);
    }

    public void markSent(long id, LocalDateTime now) {
        db.update("UPDATE commerce_notification_outbox SET state='SENT',attempts=attempts+1,last_error=NULL,sent_at=?,updated_at=? WHERE id=?", now, now, id);
    }

    /** Empty when the event is no longer open. */
    public List<Integer> lockOpenAttempts(long id) {
        return db.queryForList("SELECT attempts FROM commerce_notification_outbox WHERE id=? AND state IN ('PENDING','RETRY') FOR UPDATE", Integer.class, id);
    }

    public void recordFailure(long id, String state, int attempts, LocalDateTime nextAttemptAt, LocalDateTime now) {
        db.update("UPDATE commerce_notification_outbox SET state=?,attempts=?,next_attempt_at=?,last_error='DELIVERY_STORAGE_ERROR',updated_at=? WHERE id=?", state, attempts, nextAttemptAt, now, id);
    }
}
