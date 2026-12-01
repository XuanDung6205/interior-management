package org.example.eshop.commerce.inventory;

import org.example.eshop.commerce.order.OrderAdminAccess;
import org.example.eshop.commerce.order.OrderStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class InventoryReconciliationService {
    private final OrderStore store;
    private final OrderAdminAccess access;
    private final Clock clock;

    public InventoryReconciliationService(OrderStore store,OrderAdminAccess access,Clock clock) {
        this.store=store;this.access=access;this.clock=clock;
    }

    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> run(Long actor) {
        if(actor!=null)access.requireStaff();
        var now=LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);
        // Direct demo imports can have stock without movements. The first observation
        // anchors that stock and the highest movement ID; later mutations must explain themselves.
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
                """,now);
        var balances=store.rows("""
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
        var discrepancies=balances.stream().filter(row -> number(row,"onHand")!=number(row,"expectedOnHand")
                || number(row,"reserved")!=number(row,"expectedReserved")).toList();
        long id=store.insert("INSERT INTO inventory_reconciliation_runs(started_at,checked_count,discrepancy_count,triggered_by) VALUES(?,?,?,?)",
                now,balances.size(),discrepancies.size(),actor);
        for(var row:discrepancies)store.jdbc().update("""
                INSERT INTO inventory_reconciliation_lines(run_id,warehouse_id,variant_id,
                  recorded_on_hand,expected_on_hand,recorded_reserved,expected_reserved)
                VALUES(?,?,?,?,?,?,?)
                """,id,number(row,"warehouseId"),number(row,"variantId"),number(row,"onHand"),
                number(row,"expectedOnHand"),number(row,"reserved"),number(row,"expectedReserved"));
        return report(id);
    }

    @Transactional(readOnly=true)
    public Map<String,Object> latest() {
        access.requireStaff();
        var ids=store.jdbc().queryForList("SELECT id FROM inventory_reconciliation_runs ORDER BY id DESC LIMIT 1",Long.class);
        return ids.isEmpty()?Map.of("run",Map.of(),"lines",List.of()):report(ids.get(0));
    }

    private Map<String,Object> report(long id) {
        var result=new LinkedHashMap<String,Object>();
        result.put("run",store.rows("SELECT id,started_at AS startedAt,checked_count AS checkedCount,discrepancy_count AS discrepancyCount,triggered_by AS triggeredBy FROM inventory_reconciliation_runs WHERE id=?",id).get(0));
        result.put("lines",store.rows("""
                SELECT l.warehouse_id AS warehouseId,w.code AS warehouseCode,
                  l.variant_id AS variantId,v.sku,l.recorded_on_hand AS recordedOnHand,
                  l.expected_on_hand AS expectedOnHand,l.recorded_reserved AS recordedReserved,
                  l.expected_reserved AS expectedReserved FROM inventory_reconciliation_lines l
                JOIN warehouses w ON w.id=l.warehouse_id JOIN product_variants v ON v.id=l.variant_id
                WHERE l.run_id=? ORDER BY l.warehouse_id,l.variant_id
                """,id));
        return result;
    }

    private static long number(Map<String,Object> row,String key) {
        Object value=row.get(key);
        return value instanceof Number n?n.longValue():new java.math.BigDecimal(value.toString()).longValueExact();
    }
}
