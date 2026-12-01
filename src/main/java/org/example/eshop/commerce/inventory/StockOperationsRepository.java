package org.example.eshop.commerce.inventory;

import org.example.eshop.commerce.inventory.InventoryResponses.MovementView;
import org.example.eshop.commerce.inventory.InventoryResponses.StockBalanceView;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/** SQL for stock adjustments and transfers. Methods named lock* must run inside the caller's transaction. */
@Repository
public class StockOperationsRepository {
    public record Warehouse(long id, boolean active) {}
    public record Balance(long warehouse, long variant, int onHand, int reserved, long version) {
        int available() { return onHand - reserved; }
    }
    public record Movement(long id, long warehouse, long variant, String type, int delta,
                           String reference, String reason, long actor) {}

    private final JdbcTemplate jdbc;

    public StockOperationsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long countMovements(Long warehouseId) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM inventory_movements m" + warehouseFilter(warehouseId), Long.class,
                warehouseId == null ? new Object[]{} : new Object[]{warehouseId});
        return count == null ? 0 : count;
    }

    public List<MovementView> findMovements(Long warehouseId, int size, long offset) {
        Object[] args = warehouseId == null ? new Object[]{size, offset} : new Object[]{warehouseId, size, offset};
        return jdbc.query("""
                SELECT m.id,m.movement_type,m.warehouse_id,w.code AS warehouse_code,m.variant_id,v.sku,
                       m.quantity_delta,m.reference_code,m.reason,m.performed_by,m.created_at
                FROM inventory_movements m JOIN warehouses w ON w.id=m.warehouse_id
                JOIN product_variants v ON v.id=m.variant_id
                """ + warehouseFilter(warehouseId) + " ORDER BY m.id DESC LIMIT ? OFFSET ?", (rs, row) -> new MovementView(
                rs.getLong("id"), rs.getString("movement_type"), rs.getLong("warehouse_id"),
                rs.getString("warehouse_code"), rs.getLong("variant_id"), rs.getString("sku"),
                rs.getInt("quantity_delta"), rs.getString("reference_code"), rs.getString("reason"),
                rs.getLong("performed_by"), rs.getTimestamp("created_at").toLocalDateTime()
                        .atOffset(ZoneOffset.UTC).toString()), args);
    }

    private static String warehouseFilter(Long warehouseId) {
        return warehouseId == null ? "" : " WHERE m.warehouse_id=?";
    }

    /** Locks the user row; false when the user no longer exists. */
    public boolean lockUser(long userId) {
        return !jdbc.queryForList("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, userId).isEmpty();
    }

    /** Shared locks on one or two warehouses (ids already sorted). Missing ids are simply absent from the result. */
    public List<Warehouse> lockWarehousesShared(List<Long> ids) {
        if (ids.size() == 1) {
            return jdbc.query("SELECT id,is_active FROM warehouses WHERE id=? LOCK IN SHARE MODE",
                    (rs, row) -> new Warehouse(rs.getLong(1), rs.getBoolean(2)), ids.get(0));
        }
        return jdbc.query("SELECT id,is_active FROM warehouses WHERE id IN (?,?) ORDER BY id LOCK IN SHARE MODE",
                (rs, row) -> new Warehouse(rs.getLong(1), rs.getBoolean(2)), ids.get(0), ids.get(1));
    }

    public boolean variantExists(long variantId) {
        return !jdbc.queryForList("SELECT id FROM product_variants WHERE id=?", Long.class, variantId).isEmpty();
    }

    public void ensureBalance(long warehouseId, long variantId) {
        jdbc.update("INSERT IGNORE INTO inventory_balances(warehouse_id,variant_id) VALUES(?,?)", warehouseId, variantId);
    }

    public Balance lockBalance(long warehouseId, long variantId) {
        return jdbc.queryForObject("""
                SELECT warehouse_id,variant_id,on_hand_quantity,reserved_quantity,version
                FROM inventory_balances WHERE warehouse_id=? AND variant_id=? FOR UPDATE
                """, (rs, row) -> new Balance(rs.getLong(1), rs.getLong(2), rs.getInt(3), rs.getInt(4), rs.getLong(5)),
                warehouseId, variantId);
    }

    /**
     * Changes on-hand stock by delta only if the version is unchanged, stock stays at or above
     * what is reserved, and the result fits in an INT. Returns rows changed.
     */
    public int updateOnHand(Balance balance, int delta) {
        return jdbc.update("""
                UPDATE inventory_balances SET on_hand_quantity=on_hand_quantity+?,version=version+1
                WHERE warehouse_id=? AND variant_id=? AND version=?
                  AND on_hand_quantity+?>=reserved_quantity AND on_hand_quantity+?<=2147483647
                """, delta, balance.warehouse(), balance.variant(), balance.version(), delta, delta);
    }

    /** Returns the new movement id. */
    public long insertMovement(long warehouseId, long variantId, String type, int delta,
                               String reference, String key, String reason, long actor, LocalDateTime now) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO inventory_movements(warehouse_id,variant_id,movement_type,quantity_delta,
                                                    reference_code,idempotency_key,reason,performed_by,created_at)
                    VALUES(?,?,?,?,?,?,?,?,?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, warehouseId);
            statement.setLong(2, variantId);
            statement.setString(3, type);
            statement.setInt(4, delta);
            statement.setString(5, reference);
            statement.setString(6, key);
            statement.setString(7, reason);
            statement.setLong(8, actor);
            statement.setObject(9, now);
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    public Optional<Movement> findMovementByKey(String key) {
        return jdbc.query("""
                SELECT id,warehouse_id,variant_id,movement_type,quantity_delta,reference_code,reason,performed_by
                FROM inventory_movements WHERE idempotency_key=?
                """, (rs, row) -> new Movement(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                rs.getString(4), rs.getInt(5), rs.getString(6), rs.getString(7), rs.getLong(8)), key)
                .stream().findFirst();
    }

    /** Current balance, zero when the SKU was never stocked in that warehouse; empty if either id is unknown. */
    public Optional<StockBalanceView> findBalanceView(long warehouseId, long variantId) {
        return jdbc.query("""
                SELECT w.id AS warehouse_id,w.code,v.id AS variant_id,v.sku,
                       COALESCE(b.on_hand_quantity,0) AS on_hand_quantity,
                       COALESCE(b.reserved_quantity,0) AS reserved_quantity
                FROM warehouses w CROSS JOIN product_variants v
                LEFT JOIN inventory_balances b ON b.warehouse_id=w.id AND b.variant_id=v.id
                WHERE w.id=? AND v.id=?
                """, (rs, row) -> new StockBalanceView(rs.getLong("warehouse_id"), rs.getString("code"),
                rs.getLong("variant_id"), rs.getString("sku"), rs.getInt("on_hand_quantity"),
                rs.getInt("reserved_quantity"), rs.getInt("on_hand_quantity") - rs.getInt("reserved_quantity")),
                warehouseId, variantId).stream().findFirst();
    }
}
