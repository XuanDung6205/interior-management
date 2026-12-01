package org.example.eshop.commerce.inventory;

import org.example.eshop.commerce.order.OrderStore;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * SQL for comparing stock balances with the movements and reservations that should explain them.
 * Rows are maps keyed by the column aliases below, so they can be returned to the API as they are.
 */
@Repository
public class InventoryReconciliationRepository {
    private final OrderStore store;

    public InventoryReconciliationRepository(OrderStore store) {
        this.store = store;
    }

    /**
     * Direct demo imports can have stock without movements. The first observation anchors that
     * stock and the highest movement id; later changes must be explained by newer movements.
     */
    public void captureMissingBaselines(LocalDateTime now) {
        store.jdbc().update("""
                INSERT IGNORE INTO inventory_reconciliation_baselines
                  (warehouse_id,variant_id,on_hand_quantity,last_movement_id,captured_at)
                SELECT b.warehouse_id,b.variant_id,b.on_hand_quantity,COALESCE(MAX(m.id),0),?
                FROM inventory_balances b LEFT JOIN inventory_movements m
                  ON m.warehouse_id=b.warehouse_id AND m.variant_id=b.variant_id
                LEFT JOIN inventory_reconciliation_baselines base
                  ON base.warehouse_id=b.warehouse_id AND base.variant_id=b.variant_id
                WHERE base.warehouse_id IS NULL
                GROUP BY b.warehouse_id,b.variant_id,b.on_hand_quantity
                """, now);
    }

    /** Keys: warehouseId, variantId, onHand, reserved, expectedOnHand, expectedReserved. */
    public List<Map<String, Object>> balancesWithExpectedValues() {
        return store.rows("""
                SELECT b.warehouse_id AS warehouseId,b.variant_id AS variantId,
                  b.on_hand_quantity AS onHand,b.reserved_quantity AS reserved,
                  base.on_hand_quantity + COALESCE((SELECT SUM(m.quantity_delta)
                    FROM inventory_movements m WHERE m.warehouse_id=b.warehouse_id
                      AND m.variant_id=b.variant_id AND m.id>base.last_movement_id),0) AS expectedOnHand,
                  COALESCE((SELECT SUM(r.remaining_quantity) FROM inventory_reservations r
                    WHERE r.warehouse_id=b.warehouse_id AND r.variant_id=b.variant_id),0) AS expectedReserved
                FROM inventory_balances b JOIN inventory_reconciliation_baselines base
                  ON base.warehouse_id=b.warehouse_id AND base.variant_id=b.variant_id
                ORDER BY b.warehouse_id,b.variant_id
                """);
    }

    /** Returns the new run id. triggeredBy is null for the scheduled job. */
    public long insertRun(LocalDateTime startedAt, int checkedCount, int discrepancyCount, Long triggeredBy) {
        return store.insert("INSERT INTO inventory_reconciliation_runs(started_at,checked_count,discrepancy_count,triggered_by) VALUES(?,?,?,?)",
                startedAt, checkedCount, discrepancyCount, triggeredBy);
    }

    public void insertLine(long runId, long warehouseId, long variantId, long recordedOnHand,
                           long expectedOnHand, long recordedReserved, long expectedReserved) {
        store.jdbc().update("""
                INSERT INTO inventory_reconciliation_lines(run_id,warehouse_id,variant_id,
                  recorded_on_hand,expected_on_hand,recorded_reserved,expected_reserved)
                VALUES(?,?,?,?,?,?,?)
                """, runId, warehouseId, variantId, recordedOnHand, expectedOnHand, recordedReserved, expectedReserved);
    }

    public Optional<Long> findLatestRunId() {
        return store.jdbc().queryForList("SELECT id FROM inventory_reconciliation_runs ORDER BY id DESC LIMIT 1", Long.class)
                .stream().findFirst();
    }

    public Map<String, Object> findRun(long runId) {
        return store.rows("SELECT id,started_at AS startedAt,checked_count AS checkedCount,discrepancy_count AS discrepancyCount,triggered_by AS triggeredBy FROM inventory_reconciliation_runs WHERE id=?", runId).get(0);
    }

    public List<Map<String, Object>> findLines(long runId) {
        return store.rows("""
                SELECT l.warehouse_id AS warehouseId,w.code AS warehouseCode,
                  l.variant_id AS variantId,v.sku,l.recorded_on_hand AS recordedOnHand,
                  l.expected_on_hand AS expectedOnHand,l.recorded_reserved AS recordedReserved,
                  l.expected_reserved AS expectedReserved FROM inventory_reconciliation_lines l
                JOIN warehouses w ON w.id=l.warehouse_id JOIN product_variants v ON v.id=l.variant_id
                WHERE l.run_id=? ORDER BY l.warehouse_id,l.variant_id
                """, runId);
    }
}
