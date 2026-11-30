package org.example.eshop.commerce.payment;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.order.OrderStore;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Asks SePay about gateway payments (card, QR, NAPAS QR). Deliberately not transactional: network IO holds no database lock. */
@Service
public class SePayGatewayService {
    private static final int BATCH = 5;
    private static final int LATE_HOURS = 72;
    private final OrderStore store;
    private final SePayGatewayClient client;
    private final SePayGatewayCollection collection;
    private final SePayGatewaySettings settings;
    private final Clock clock;

    public SePayGatewayService(OrderStore store, SePayGatewayClient client, SePayGatewayCollection collection, SePayGatewaySettings settings, Clock clock) {
        this.store = store;
        this.client = client;
        this.collection = collection;
        this.settings = settings;
        this.clock = clock;
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    public SePayGatewayCollection.Result verify(long payment) {
        return check(payment).result();
    }

    /** {@code unpaid} is true only when SePay answered and shows neither a captured order nor an approved payment. */
    private record Check(SePayGatewayCollection.Result result, boolean unpaid) {}

    private Check check(long payment) {
        settings.requireEnabled();
        var rows = store.rows("SELECT p.status,o.order_number AS orderNumber FROM payments p JOIN orders o ON o.id=p.order_id WHERE p.id=? AND p.provider=?",
                payment, SePayGatewaySettings.PROVIDER);
        if (rows.isEmpty()) throw CommerceException.conflict("ONLINE_PAYMENT_REQUIRED", "Khoản thanh toán không phải thanh toán online qua SePay.");
        if ("SUCCEEDED".equals(rows.get(0).get("status"))) return new Check(SePayGatewayCollection.Result.CONFIRMED, false);
        try {
            String invoice = SePayGatewayPayments.invoice(rows.get(0).get("orderNumber").toString(), payment);
            var found = client.order(invoice);
            var result = found.map(order -> collection.record(payment, order)).orElse(SePayGatewayCollection.Result.PENDING);
            checked(payment, result.name(), result == SePayGatewayCollection.Result.MISMATCH);
            boolean unpaid = result == SePayGatewayCollection.Result.PENDING && found.map(order -> invoice.equals(order.invoice())
                    && !"CAPTURED".equals(order.status())
                    && order.transactions().stream().noneMatch(t -> "PAYMENT".equals(t.type()) && "APPROVED".equals(t.status()))).orElse(true);
            return new Check(result, unpaid);
        } catch (RuntimeException failure) {
            checked(payment, "API_OR_PROCESSING_ERROR", true);
            throw failure;
        }
    }

    /** Failed checks back off (up to an hour); ordinary pending checks repeat each minute. */
    private void checked(long payment, String result, boolean failed) {
        int attempts = failed ? Math.min(1_000_000, store.jdbc().queryForObject("SELECT sepay_check_attempts FROM payments WHERE id=?", Integer.class, payment) + 1) : 0;
        long delay = failed ? Math.min(3600, 60L << Math.min(attempts, 6)) : 60;
        store.jdbc().update("UPDATE payments SET sepay_last_check_at=?,sepay_last_check_result=?,sepay_check_attempts=?,sepay_next_check_at=? WHERE id=?",
                now(), result, attempts, now().plusSeconds(delay), payment);
    }

    /**
     * Pending gateway payments, plus recently cancelled orders whose money may still arrive. An overdue unpaid order is
     * cancelled here, right after SePay's negative answer; a manual check never cancels anything.
     */
    public Map<String, Object> runBatch() {
        var stats = new LinkedHashMap<String, Object>();
        int scanned = 0, confirmed = 0, expired = 0, failed = 0;
        if (settings.enabled()) {
            var at = now();
            List<Map<String, Object>> due = store.rows("SELECT p.id FROM payments p JOIN orders o ON o.id=p.order_id WHERE p.provider=? AND (p.sepay_next_check_at IS NULL OR p.sepay_next_check_at<=?) AND ((p.status='PENDING' AND o.status<>'CANCELLED') OR (o.status='CANCELLED' AND p.status IN ('PENDING','CANCELLED','EXPIRED') AND o.cancelled_at>=?)) ORDER BY COALESCE(p.sepay_next_check_at,p.created_at),p.id LIMIT ?",
                    SePayGatewaySettings.PROVIDER, at, at.minusHours(LATE_HOURS), BATCH);
            for (var row : due) {
                scanned++;
                try {
                    long payment = ((Number) row.get("id")).longValue();
                    var check = check(payment);
                    if (check.result() == SePayGatewayCollection.Result.CONFIRMED) confirmed++;
                    else if (check.unpaid() && collection.expire(payment)) expired++;
                } catch (RuntimeException ignored) {
                    failed++;
                }
            }
        }
        stats.put("scanned", scanned);
        stats.put("confirmed", confirmed);
        stats.put("expired", expired);
        stats.put("failed", failed);
        return stats;
    }
}
