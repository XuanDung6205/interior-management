package org.example.eshop.commerce.vector;

import org.example.eshop.commerce.common.CommerceException;
import org.springframework.dao.DataAccessException;
import org.example.eshop.commerce.vector.VectorOutboxRepository.Candidate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.*;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class VectorRuntime {
    public record EnqueueResult(int queued, int skipped, long nextAfterId, boolean hasMore) {}
    public record RunResult(int scanned, int indexed, int deleted, int retried, int failed, int skipped) {}
    private record Claim(long id, long productId, String token, int attempt, VectorCatalog.Document document) {}
    private enum Completion { INDEXED, SKIPPED }
    private final VectorOutboxRepository outbox;
    private final VectorCatalog catalog;
    private final Clock clock;
    private final VectorSettings settings;
    private final GeminiEmbeddingClient embeddings;
    private final TransactionTemplate transactions;
    private final AtomicLong discoveryCursor = new AtomicLong();

    public VectorRuntime(VectorOutboxRepository outbox, VectorCatalog catalog, Clock clock, VectorSettings settings,
                         GeminiEmbeddingClient embeddings, PlatformTransactionManager transactionManager) {
        this.outbox = outbox; this.catalog = catalog; this.clock = clock; this.settings = settings; this.embeddings = embeddings;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.transactions.setTimeout(10);
    }

    public Map<String, Object> snapshot() {
        var counts = new LinkedHashMap<String, Object>();
        for (String state : List.of("pending", "retry", "sent", "dead", "leased")) counts.put(state, 0L);
        long indexed = 0;
        List<Map<String, Object>> dead = List.of();
        try {
            indexed = outbox.countIndexedProducts();
            for (var row : outbox.countByState())
                counts.put(row.get("state").toString().toLowerCase(Locale.ROOT), row.get("total"));
            counts.put("leased", outbox.countLeased(now()));
            dead = outbox.findDead();
        } catch (DataAccessException legacySchema) {
            // Opt-in deployments may still be running the historical schema while disabled.
            if (settings.enabled()) throw schemaUnavailable();
        }
        return Map.of("enabled", settings.enabled(), "configured", settings.configured(), "model", VectorSettings.MODEL,
                "dimensions", VectorSettings.DIMENSIONS, "batchSize", settings.batchSize(),
                "intervalSeconds", settings.intervalSeconds(), "indexedProducts", indexed, "outbox", counts, "deadEvents", dead);
    }

    /** Bounded manual enqueue is useful even before an API key is installed. No provider IO. */
    public EnqueueResult enqueuePage(Long afterId, Integer limit, Long actor) {
        return enqueuePage(afterId, limit, actor, false);
    }

    /** Force re-embeds products even when their current vector fingerprint is unchanged. */
    public EnqueueResult enqueuePage(Long afterId, Integer limit, Long actor, boolean force) {
        long after = afterId == null ? 0 : afterId;
        if (after < 0 || limit == null || limit < 1 || limit > 100)
            throw CommerceException.invalid(Map.of("limit", "Số lượng phải từ 1 đến 100; mã bắt đầu không được âm."));
        try {
            var ids = catalog.ids(after, limit + 1);
            int queued = 0, skipped = 0;
            for (long id : ids.subList(0, Math.min(limit, ids.size()))) {
                boolean added = Boolean.TRUE.equals(transactions.execute(tx -> {
                    var document = catalog.load(id, true);
                    return document != null && ensureQueued(document, actor, force);
                }));
                if (added) queued++; else skipped++;
                after = id;
            }
            return new EnqueueResult(queued, skipped, after, ids.size() > limit);
        } catch (DataAccessException legacySchema) { throw schemaUnavailable(); }
    }

    /** Each claim/persist is its own short transaction. HTTP executes after every claim has committed. */
    public RunResult runBatch() {
        if (!settings.enabled()) throw CommerceException.conflict("VECTOR_DISABLED", "Lập chỉ mục vector đang tắt.");
        if (!settings.configured()) throw CommerceException.conflict("VECTOR_NOT_CONFIGURED", "Cần cấu hình GEMINI_API_KEY trước khi lập chỉ mục.");
        if (TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("Vector IO must run outside a database transaction");
        try {
            var discovery = enqueuePage(discoveryCursor.get(), settings.batchSize(), null);
            discoveryCursor.set(discovery.hasMore() ? discovery.nextAfterId() : 0);
            var candidates = outbox.findDue(now(), settings.batchSize());
            int indexed = 0, deleted = 0, retried = 0, failed = 0, skipped = 0;
            for (var candidate : candidates) {
                Claim claim = transactions.execute(tx -> claim(candidate));
                if (claim == null) { skipped++; continue; }
                try {
                    float[] vector = embeddings.document(claim.document().text());
                    Completion completion = transactions.execute(tx -> persist(claim, vector));
                    if (completion == Completion.INDEXED) indexed++;
                    else skipped++;
                } catch (RuntimeException failure) {
                    String code = failure instanceof EmbeddingFailure ? failure.getMessage() : "VECTOR_INDEX_FAILED";
                    String state = transactions.execute(tx -> fail(claim, code));
                    if (state == null) skipped++;
                    else { failed++; if ("RETRY".equals(state)) retried++; }
                }
            }
            return new RunResult(candidates.size(), indexed, deleted, retried, failed, skipped);
        } catch (DataAccessException legacySchema) { throw schemaUnavailable(); }
    }

    public Map<String, Object> retry(long id, String reason, long actor) {
        if (reason == null || reason.isBlank() || reason.trim().length() > 1000)
            throw CommerceException.invalid(Map.of("reason", "Nhập lý do thử lại từ 1 đến 1000 ký tự."));
        var products = outbox.findProductIdOfTask(id);
        if (products.isEmpty()) throw CommerceException.notFound("Không tìm thấy tác vụ vector.");
        transactions.executeWithoutResult(tx -> {
            var document = catalog.load(products.get(0), true);
            if (document == null) throw CommerceException.notFound("Không tìm thấy sản phẩm.");
            var states = outbox.lockTaskState(id);
            if (states.isEmpty()) throw CommerceException.notFound("Không tìm thấy tác vụ vector.");
            if (!"DEAD".equals(states.get(0))) throw CommerceException.conflict("VECTOR_NOT_DEAD", "Chỉ tác vụ DEAD mới được thử lại thủ công.");
            supersedePending(document.productId());
            outbox.retryDead(id, document.fingerprint(), "UPSERT", reason.trim(), actor, now());
        });
        return snapshot();
    }

    private boolean ensureQueued(VectorCatalog.Document document, Long actor) {
        return ensureQueued(document, actor, false);
    }

    private boolean ensureQueued(VectorCatalog.Document document, Long actor, boolean force) {
        if (force) outbox.supersedeDeadTasks(document.productId(), now());
        var indexed = outbox.findIndexState(document.productId());
        if (!force && !indexed.isEmpty() && document.fingerprint().equals(indexed.get(0).get("catalog_fingerprint")) &&
                VectorSettings.MODEL.equals(indexed.get(0).get("embedding_model"))) return false;
        var latest = outbox.findLatestTask(document.productId());
        if (!latest.isEmpty() && document.fingerprint().equals(latest.get(0).get("requested_fingerprint")) &&
                Set.of("PENDING", "RETRY", "DEAD").contains(latest.get(0).get("state"))) return false;
        supersedePending(document.productId());
        outbox.insertTask(document.productId(), "UPSERT", document.fingerprint(), actor, now());
        return true;
    }

    private void supersedePending(long productId) {
        outbox.supersedeOpenTasks(productId, now());
    }

    private Claim claim(Candidate candidate) {
        // All paths lock product before outbox: enqueue, retry, persist and claim have one lock order.
        var document = catalog.load(candidate.productId(), true);
        if (document == null) return null; // Product deletion cascades both owned vectors and tasks.
        var events = outbox.lockTask(candidate.id());
        if (events.isEmpty()) return null;
        var event = events.get(0);
        if (!Set.of("PENDING", "RETRY").contains(event.get("state")) || afterNow(event.get("next_attempt_at")) || afterNow(event.get("lease_until"))) return null;
        if (event.get("requested_fingerprint") != null && !document.fingerprint().equals(event.get("requested_fingerprint"))) {
            sent(candidate.id(), "VECTOR_SUPERSEDED"); ensureQueued(document, null); return null;
        }
        int attempts = ((Number) event.get("attempts")).intValue();
        if (attempts >= settings.maxAttempts()) {
            outbox.markDead(candidate.id(), "VECTOR_LEASE_EXHAUSTED", now());
            return null;
        }
        String token = UUID.randomUUID().toString();
        outbox.lease(candidate.id(), token, now().plusSeconds(60), document.fingerprint(), "UPSERT", now());
        return new Claim(candidate.id(), candidate.productId(), token, attempts + 1, document);
    }

    private Completion persist(Claim claim, float[] vector) {
        var current = catalog.load(claim.productId(), true);
        if (current == null || !ownsLease(claim)) return Completion.SKIPPED;
        if (!current.fingerprint().equals(claim.document().fingerprint())) {
            sent(claim.id(), "VECTOR_SUPERSEDED"); ensureQueued(current, null); return Completion.SKIPPED;
        }
        boolean existing = outbox.hasVector(current.productId());
        String text = GeminiEmbeddingClient.vectorText(vector);
        if (!existing) {
            String stableId = UUID.nameUUIDFromBytes(("eshop:catalog-product:" + current.productId()).getBytes(StandardCharsets.UTF_8)).toString();
            outbox.insertVector(stableId, current.text(), text, current.productId(), current.fingerprint(), VectorSettings.MODEL, now());
        } else outbox.updateVector(current.productId(), current.text(), text, current.fingerprint(), VectorSettings.MODEL, now());
        sent(claim.id(), null);
        return Completion.INDEXED;
    }

    private String fail(Claim claim, String code) {
        if (catalog.load(claim.productId(), true) == null || !ownsLease(claim)) return null;
        String state = claim.attempt() >= settings.maxAttempts() ? "DEAD" : "RETRY";
        long delay = Math.min(3600L, 30L * (1L << Math.min(10, claim.attempt() - 1)));
        outbox.scheduleRetry(claim.id(), claim.token(), state, now().plusSeconds(delay), code, now());
        return state;
    }

    private boolean ownsLease(Claim claim) {
        return outbox.lockOwnedLease(claim.id(), claim.token(), now());
    }

    private void sent(long id, String error) {
        outbox.markSent(id, error, now());
    }
    private boolean afterNow(Object value) {
        return value instanceof Timestamp time ? time.toLocalDateTime().isAfter(now()) :
                value instanceof LocalDateTime localTime && localTime.isAfter(now());
    }
    private LocalDateTime now() { return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC); }
    private static CommerceException schemaUnavailable() { return CommerceException.conflict("VECTOR_SCHEMA_UNAVAILABLE", "Cần cập nhật cấu trúc cơ sở dữ liệu vector trước khi lập chỉ mục."); }
}
