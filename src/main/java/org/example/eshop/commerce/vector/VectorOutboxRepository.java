package org.example.eshop.commerce.vector;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * SQL for the vector reindex outbox (commerce_vector_reindex_outbox) and the product vectors
 * (vector_store). Methods named lock* use FOR UPDATE; callers lock the product first.
 */
@Repository
public class VectorOutboxRepository {
    private static final double MIN_COSINE_SIMILARITY = 0.65d;
    private static final double MAX_COSINE_DISTANCE = 1.0d - MIN_COSINE_SIMILARITY;
    public record Candidate(long id, long productId) {}

    private final JdbcTemplate jdbc;

    public VectorOutboxRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ---- Status for the operations screen

    public long countIndexedProducts() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM vector_store WHERE catalog_product_id IS NOT NULL", Long.class);
    }

    /** Keys state, total. */
    public List<Map<String,Object>> countByState() {
        return jdbc.queryForList("SELECT state,COUNT(*) AS total FROM commerce_vector_reindex_outbox GROUP BY state");
    }

    public Long countLeased(LocalDateTime now) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM commerce_vector_reindex_outbox
                WHERE state IN ('PENDING','RETRY') AND lease_until>?
                """, Long.class, now);
    }

    /** 20 most recent DEAD tasks; unknown error texts are shown as VECTOR_FAILED. */
    public List<Map<String,Object>> findDead() {
        return jdbc.queryForList("""
                SELECT id,product_id AS productId,attempts,
                CASE WHEN last_error REGEXP '^VECTOR_[A-Z_]+$' THEN last_error ELSE 'VECTOR_FAILED' END AS lastError,
                updated_at AS updatedAt FROM commerce_vector_reindex_outbox
                WHERE state='DEAD' ORDER BY updated_at DESC,id DESC LIMIT 20
                """);
    }

    // ---- Queue

    public List<Candidate> findDue(LocalDateTime now, int limit) {
        return jdbc.query("""
                SELECT id,product_id FROM commerce_vector_reindex_outbox
                WHERE state IN ('PENDING','RETRY') AND next_attempt_at<=?
                  AND (lease_until IS NULL OR lease_until<=?)
                ORDER BY next_attempt_at,id LIMIT ?
                """, (rs, n) -> new Candidate(rs.getLong("id"), rs.getLong("product_id")), now, now, limit);
    }

    public List<Long> findProductIdOfTask(long taskId) {
        return jdbc.queryForList("SELECT product_id FROM commerce_vector_reindex_outbox WHERE id=?", Long.class, taskId);
    }

    public List<String> lockTaskState(long taskId) {
        return jdbc.queryForList("SELECT state FROM commerce_vector_reindex_outbox WHERE id=? FOR UPDATE", String.class, taskId);
    }

    /** Every raw column of the task, locked. */
    public List<Map<String,Object>> lockTask(long taskId) {
        return jdbc.queryForList("SELECT * FROM commerce_vector_reindex_outbox WHERE id=? FOR UPDATE", taskId);
    }

    /** Puts a DEAD task back in the queue with a fresh attempt count. */
    public void retryDead(long taskId, String fingerprint, String action, String reason, long actor, LocalDateTime now) {
        jdbc.update("""
                UPDATE commerce_vector_reindex_outbox SET state='RETRY',attempts=0,next_attempt_at=?,last_error=NULL,
                processed_at=NULL,lease_token=NULL,lease_until=NULL,requested_fingerprint=?,action=?,
                retry_reason=?,retried_by=?,retried_at=?,updated_at=? WHERE id=?
                """, now, fingerprint, action, reason, actor, now, now, taskId);
    }

    /** Keys state, requested_fingerprint of the product's newest task. */
    public List<Map<String,Object>> findLatestTask(long productId) {
        return jdbc.queryForList("""
                SELECT state,requested_fingerprint FROM commerce_vector_reindex_outbox WHERE product_id=? ORDER BY id DESC LIMIT 1
                """, productId);
    }

    public void insertTask(long productId, String action, String fingerprint, Long requestedBy, LocalDateTime now) {
        jdbc.update("""
                INSERT INTO commerce_vector_reindex_outbox(product_id,action,state,next_attempt_at,requested_fingerprint,requested_by,created_at,updated_at)
                VALUES(?,?,'PENDING',?,?,?,?,?)
                """, productId, action, now, fingerprint, requestedBy, now, now);
    }

    /** Closes older open tasks of the product; a newer task replaces them. */
    public void supersedeOpenTasks(long productId, LocalDateTime now) {
        jdbc.update("""
                UPDATE commerce_vector_reindex_outbox SET state='SENT',last_error='VECTOR_SUPERSEDED',processed_at=?,
                lease_token=NULL,lease_until=NULL,updated_at=? WHERE product_id=? AND state IN ('PENDING','RETRY')
                """, now, now, productId);
    }

    public void supersedeDeadTasks(long productId, LocalDateTime now) {
        jdbc.update("""
                UPDATE commerce_vector_reindex_outbox SET state='SENT',last_error='VECTOR_SUPERSEDED',processed_at=?,
                lease_token=NULL,lease_until=NULL,updated_at=? WHERE product_id=? AND state='DEAD'
                """, now, now, productId);
    }

    public void markDead(long taskId, String error, LocalDateTime now) {
        jdbc.update("UPDATE commerce_vector_reindex_outbox SET state='DEAD',last_error=?,lease_token=NULL,lease_until=NULL,updated_at=? WHERE id=?", error, now, taskId);
    }

    /** Leases the task for 60 seconds and counts the attempt. */
    public void lease(long taskId, String token, LocalDateTime leaseUntil, String fingerprint, String action, LocalDateTime now) {
        jdbc.update("""
                UPDATE commerce_vector_reindex_outbox SET attempts=attempts+1,lease_token=?,lease_until=?,
                requested_fingerprint=?,action=?,updated_at=? WHERE id=?
                """, token, leaseUntil, fingerprint, action, now, taskId);
    }

    /** True while this worker still holds an unexpired lease on an open task (row stays locked). */
    public boolean lockOwnedLease(long taskId, String token, LocalDateTime now) {
        return !jdbc.queryForList("""
                SELECT id FROM commerce_vector_reindex_outbox WHERE id=? AND lease_token=?
                AND state IN ('PENDING','RETRY') AND lease_until>? FOR UPDATE
                """, Long.class, taskId, token, now).isEmpty();
    }

    public void scheduleRetry(long taskId, String token, String state, LocalDateTime nextAttemptAt, String error, LocalDateTime now) {
        jdbc.update("""
                UPDATE commerce_vector_reindex_outbox SET state=?,next_attempt_at=?,last_error=?,lease_token=NULL,lease_until=NULL,updated_at=?
                WHERE id=? AND lease_token=?
                """, state, nextAttemptAt, error, now, taskId, token);
    }

    /** error is null for a successful index. */
    public void markSent(long taskId, String error, LocalDateTime now) {
        jdbc.update("""
                UPDATE commerce_vector_reindex_outbox SET state='SENT',processed_at=?,updated_at=?,last_error=?,
                lease_token=NULL,lease_until=NULL WHERE id=?
                """, now, now, error, taskId);
    }

    // ---- Product vectors

    /** Keys catalog_fingerprint, embedding_model. */
    public List<Map<String,Object>> findIndexState(long productId) {
        return jdbc.queryForList("SELECT catalog_fingerprint,embedding_model FROM vector_store WHERE catalog_product_id=?", productId);
    }

    public boolean hasVector(long productId) {
        return !jdbc.queryForList("SELECT id FROM vector_store WHERE catalog_product_id=?", String.class, productId).isEmpty();
    }

    /** vectorText is the VEC_FromText literal of the embedding. */
    public void insertVector(String id, String content, String vectorText, long productId, String fingerprint, String model, LocalDateTime now) {
        jdbc.update("""
                INSERT INTO vector_store(id,content,metadata,embedding,catalog_product_id,catalog_fingerprint,embedding_model,indexed_at)
                VALUES(?,?,'{}',VEC_FromText(?),?,?,?,?)
                """, id, content, vectorText, productId, fingerprint, model, now);
    }

    public void updateVector(long productId, String content, String vectorText, String fingerprint, String model, LocalDateTime now) {
        jdbc.update("""
                UPDATE vector_store SET content=?,embedding=VEC_FromText(?),catalog_fingerprint=?,embedding_model=?,indexed_at=?
                WHERE catalog_product_id=?
                """, content, vectorText, fingerprint, model, now, productId);
    }

    /** Currently visible products above the minimum cosine similarity, for this model. */
    public List<Long> findNearestActiveProducts(String model, String vectorText, int limit) {
        return jdbc.queryForList("""
                SELECT nearest.catalog_product_id FROM (
                    SELECT v.catalog_product_id,
                           VEC_DISTANCE_COSINE(v.embedding,VEC_FromText(?)) AS cosine_distance
                    FROM vector_store v
                    JOIN products p ON p.id=v.catalog_product_id
                    JOIN categories c ON c.id=p.category_id
                    WHERE p.status='ACTIVE' AND c.is_active=1 AND v.embedding_model=?
                    ORDER BY VEC_DISTANCE_COSINE(v.embedding,VEC_FromText(?)),v.catalog_product_id
                    LIMIT ?
                ) nearest
                WHERE nearest.cosine_distance<=?
                ORDER BY nearest.cosine_distance,nearest.catalog_product_id
                """, Long.class, vectorText, model, vectorText, limit, MAX_COSINE_DISTANCE);
    }
}
