package org.example.eshop.commerce.inventory;

import org.example.eshop.commerce.inventory.InventoryResponses.ReceiptEntry;
import org.example.eshop.commerce.inventory.InventoryResponses.ReceiptView;
import org.example.eshop.commerce.inventory.InventoryResponses.WarehouseView;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/** SQL for stock receipts. Methods named lock* must run inside the caller's transaction. */
@Repository
public class InventoryReceiptRepository {
    public record ExistingReceipt(long id, long warehouseId, long variantId, int quantity,
                                  String referenceCode, String reason, long performedBy) {}
    public record WarehouseState(String code, boolean active) {}
    public record VariantState(String sku, String variantStatus, String productStatus) {}
    public record Balance(int onHand, int reserved, long version) {}

    private final JdbcTemplate jdbc;

    public InventoryReceiptRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<WarehouseView> findActiveWarehouses() {
        return jdbc.query("SELECT id,code,name FROM warehouses WHERE is_active=1 ORDER BY code,id",
                (rs, row) -> new WarehouseView(rs.getLong("id"), rs.getString("code"), rs.getString("name")));
    }

    public long countReceipts(Long warehouseId) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM inventory_movements m" + receiptFilter(warehouseId), Long.class,
                warehouseId == null ? new Object[]{} : new Object[]{warehouseId});
        return count == null ? 0 : count;
    }

    public List<ReceiptEntry> findReceipts(Long warehouseId, int size, long offset) {
        Object[] args = warehouseId == null ? new Object[]{size, offset} : new Object[]{warehouseId, size, offset};
        return jdbc.query("""
                SELECT m.id,m.warehouse_id,w.code AS warehouse_code,m.variant_id,v.sku,
                       m.quantity_delta,m.reference_code,m.reason,m.performed_by,m.created_at
                FROM inventory_movements m JOIN warehouses w ON w.id=m.warehouse_id
                JOIN product_variants v ON v.id=m.variant_id
                """ + receiptFilter(warehouseId) + " ORDER BY m.id DESC LIMIT ? OFFSET ?", (rs, row) -> new ReceiptEntry(
                rs.getLong("id"), rs.getLong("warehouse_id"), rs.getString("warehouse_code"),
                rs.getLong("variant_id"), rs.getString("sku"), rs.getInt("quantity_delta"),
                rs.getString("reference_code"), rs.getString("reason"), rs.getLong("performed_by"),
                rs.getTimestamp("created_at").toLocalDateTime().atOffset(ZoneOffset.UTC).toString()), args);
    }

    private static String receiptFilter(Long warehouseId) {
        return " WHERE m.movement_type='RECEIPT'" + (warehouseId == null ? "" : " AND m.warehouse_id=?");
    }

    /** Locks the user row; false when the user no longer exists. */
    public boolean lockUser(long userId) {
        return !jdbc.queryForList("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, userId).isEmpty();
    }

    public Optional<ExistingReceipt> findReceiptByKey(String key) {
        return jdbc.query("""
                SELECT id,warehouse_id,variant_id,quantity_delta,reference_code,reason,performed_by
                FROM inventory_movements WHERE idempotency_key=? AND movement_type='RECEIPT'
                """, (rs, row) -> new ExistingReceipt(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                rs.getInt(4), rs.getString(5), rs.getString(6), rs.getLong(7)), key)
                .stream().findFirst();
    }

    /** Shared lock: the warehouse cannot be deactivated until this transaction ends. */
    public Optional<WarehouseState> lockWarehouseShared(long warehouseId) {
        return jdbc.query("SELECT id,code,is_active FROM warehouses WHERE id=? LOCK IN SHARE MODE",
                (rs, row) -> new WarehouseState(rs.getString("code"), rs.getBoolean("is_active")), warehouseId)
                .stream().findFirst();
    }

    public Optional<VariantState> findVariant(long variantId) {
        return jdbc.query("""
                SELECT v.sku,v.status AS variant_status,p.status AS product_status
                FROM product_variants v JOIN products p ON p.id=v.product_id WHERE v.id=?
                """, (rs, row) -> new VariantState(rs.getString("sku"), rs.getString("variant_status"),
                rs.getString("product_status")), variantId).stream().findFirst();
    }

    public void ensureBalance(long warehouseId, long variantId) {
        jdbc.update("INSERT IGNORE INTO inventory_balances(warehouse_id,variant_id) VALUES(?,?)", warehouseId, variantId);
    }

    public Balance lockBalance(long warehouseId, long variantId) {
        return jdbc.queryForObject("""
                SELECT on_hand_quantity,reserved_quantity,version FROM inventory_balances
                WHERE warehouse_id=? AND variant_id=? FOR UPDATE
                """, (rs, row) -> new Balance(rs.getInt(1), rs.getInt(2), rs.getLong(3)), warehouseId, variantId);
    }

    /** Adds stock only if the balance version is unchanged and the result fits in an INT. Returns rows changed. */
    public int addOnHand(long warehouseId, long variantId, int quantity, long version) {
        return jdbc.update("""
                UPDATE inventory_balances SET on_hand_quantity=on_hand_quantity+?,version=version+1
                WHERE warehouse_id=? AND variant_id=? AND version=? AND on_hand_quantity<=?
                """, quantity, warehouseId, variantId, version, Integer.MAX_VALUE - quantity);
    }

    /** Returns the new movement id. */
    public long insertReceipt(long warehouseId, long variantId, int quantity, String referenceCode,
                              String key, String reason, long actorId, LocalDateTime now) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO inventory_movements(warehouse_id,variant_id,movement_type,quantity_delta,
                                                    reference_code,idempotency_key,reason,performed_by,created_at)
                    VALUES(?,?,'RECEIPT',?,?,?,?,?,?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, warehouseId);
            statement.setLong(2, variantId);
            statement.setInt(3, quantity);
            statement.setString(4, referenceCode);
            statement.setString(5, key);
            statement.setString(6, reason);
            statement.setLong(7, actorId);
            statement.setObject(8, now);
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    public ReceiptView view(long movementId, boolean replayed) {
        return jdbc.queryForObject("""
                SELECT m.id,m.warehouse_id,w.code AS warehouse_code,m.variant_id,v.sku,
                       m.quantity_delta,b.on_hand_quantity,b.reserved_quantity,m.reference_code,m.created_at
                FROM inventory_movements m JOIN warehouses w ON w.id=m.warehouse_id
                JOIN product_variants v ON v.id=m.variant_id
                JOIN inventory_balances b ON b.warehouse_id=m.warehouse_id AND b.variant_id=m.variant_id
                WHERE m.id=?
                """, (rs, row) -> new ReceiptView(rs.getLong("id"), rs.getLong("warehouse_id"),
                rs.getString("warehouse_code"), rs.getLong("variant_id"), rs.getString("sku"),
                rs.getInt("quantity_delta"), rs.getInt("on_hand_quantity"), rs.getInt("reserved_quantity"),
                rs.getInt("on_hand_quantity") - rs.getInt("reserved_quantity"), rs.getString("reference_code"),
                rs.getTimestamp("created_at").toLocalDateTime().atOffset(ZoneOffset.UTC).toString(), replayed), movementId);
    }
}
