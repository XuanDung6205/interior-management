package org.example.eshop.commerce.inventory;

import org.example.eshop.commerce.inventory.InventoryResponses.DispatchItem;
import org.example.eshop.commerce.inventory.InventoryResponses.HoldView;
import org.example.eshop.commerce.inventory.InventoryResponses.QueueItem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * SQL for dispatching held stock. Methods named lock* must run inside the caller's transaction;
 * the service decides the lock order (users, order, coupon, payments, warehouses, holds, balances).
 */
@Repository
public class OrderDispatchRepository {
    public record OrderRow(long id, Long owner, String number, String status, Long couponId, boolean assemblyRequested) {}
    public record Hold(long id, long itemId, long warehouseId, long variantId, String sku, int remaining, boolean assemblyRequired) {}
    public record Balance(long warehouseId, long variantId, int onHand, int reserved, long version) {}
    public record PriorShipment(long id, long orderId, long warehouseId, String carrier, String tracking, String note) {}
    public record ShipmentRow(long id, long orderId, long warehouseId, String status, String carrier, String trackingNumber) {}

    private static final String QUEUE_FROM = """
            FROM orders o JOIN order_items oi ON oi.order_id=o.id
            JOIN inventory_reservations r ON r.order_item_id=oi.id
            WHERE o.status IN ('PENDING_CONFIRMATION','CONFIRMED','PROCESSING')
              AND r.remaining_quantity>0
            """;

    private final JdbcTemplate jdbc;

    public OrderDispatchRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long countQueue() {
        Long count = jdbc.queryForObject("SELECT COUNT(DISTINCT o.id) " + QUEUE_FROM, Long.class);
        return count == null ? 0 : count;
    }

    public List<QueueItem> findQueue(int size, long offset) {
        return jdbc.query("""
                SELECT o.id,o.order_number,o.status,SUM(r.remaining_quantity) AS remaining
                """ + QUEUE_FROM + " GROUP BY o.id,o.order_number,o.status ORDER BY o.id DESC LIMIT ? OFFSET ?",
                (rs, row) -> new QueueItem(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getInt(4)),
                size, offset);
    }

    public List<HoldView> findHolds(long orderId) {
        return jdbc.query("""
                SELECT r.id,r.order_item_id,r.warehouse_id,w.code,oi.sku,r.quantity,
                       r.fulfilled_quantity,r.released_quantity,r.remaining_quantity
                FROM inventory_reservations r JOIN order_items oi ON oi.id=r.order_item_id
                JOIN warehouses w ON w.id=r.warehouse_id
                WHERE oi.order_id=? ORDER BY r.variant_id,r.warehouse_id,r.id
                """, (rs, row) -> new HoldView(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                rs.getString(4), rs.getString(5), rs.getInt(6), rs.getInt(7), rs.getInt(8), rs.getInt(9)), orderId);
    }

    public Optional<OrderRow> findOrder(long id, boolean lock) {
        return jdbc.query("SELECT id,user_id,order_number,status,coupon_id,assembly_requested FROM orders WHERE id=?" + (lock ? " FOR UPDATE" : ""),
                (rs, row) -> new OrderRow(rs.getLong(1), (Long) rs.getObject(2), rs.getString(3),
                        rs.getString(4), (Long) rs.getObject(5), rs.getBoolean(6)), id)
                .stream().findFirst();
    }

    public void lockUser(long userId) {
        jdbc.queryForList("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, userId);
    }

    public void lockCoupon(long couponId) {
        jdbc.queryForList("SELECT id FROM coupons WHERE id=? FOR UPDATE", Long.class, couponId);
    }

    public void lockPayments(long orderId) {
        jdbc.queryForList("SELECT id FROM payments WHERE order_id=? ORDER BY id FOR UPDATE", Long.class, orderId);
    }

    /** Money collected, plus live COD receivables that have not expired at {@code checkedAt}. */
    public BigDecimal coveredAmount(long orderId, LocalDateTime checkedAt) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(CASE WHEN status='SUCCEEDED' OR (method='COD' AND provider='COD' AND status='PENDING' AND (expires_at IS NULL OR expires_at>?)) THEN amount ELSE 0 END),0) FROM payments WHERE order_id=?",
                BigDecimal.class, checkedAt, orderId);
    }

    public BigDecimal grandTotal(long orderId) {
        return jdbc.queryForObject("SELECT grand_total FROM orders WHERE id=?", BigDecimal.class, orderId);
    }

    /** Shared locks on every warehouse; each entry is (id, active). */
    public List<Map.Entry<Long, Boolean>> lockWarehousesShared() {
        return jdbc.query("SELECT id,is_active FROM warehouses ORDER BY id LOCK IN SHARE MODE",
                (rs, row) -> Map.entry(rs.getLong(1), rs.getBoolean(2)));
    }

    /** All reservations of the order, locked, in variant then warehouse order. */
    public List<Hold> lockHolds(long orderId) {
        return jdbc.query("""
                SELECT r.id,r.order_item_id,r.warehouse_id,r.variant_id,oi.sku,r.remaining_quantity,oi.assembly_required
                FROM inventory_reservations r JOIN order_items oi ON oi.id=r.order_item_id
                WHERE oi.order_id=? ORDER BY r.variant_id,r.warehouse_id,r.id FOR UPDATE
                """, (rs, row) -> new Hold(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                rs.getLong(4), rs.getString(5), rs.getInt(6), rs.getBoolean(7)), orderId);
    }

    public Optional<Balance> lockBalance(long warehouseId, long variantId) {
        return jdbc.query("""
                SELECT warehouse_id,variant_id,on_hand_quantity,reserved_quantity,version
                FROM inventory_balances WHERE warehouse_id=? AND variant_id=? FOR UPDATE
                """, (rs, row) -> new Balance(rs.getLong(1), rs.getLong(2), rs.getInt(3),
                rs.getInt(4), rs.getLong(5)), warehouseId, variantId).stream().findFirst();
    }

    /** Takes quantity out of both on-hand and reserved stock if the version is unchanged. Returns rows changed. */
    public int shipFromBalance(Balance balance, int quantity) {
        return jdbc.update("""
                UPDATE inventory_balances SET on_hand_quantity=on_hand_quantity-?,
                    reserved_quantity=reserved_quantity-?,version=version+1
                WHERE warehouse_id=? AND variant_id=? AND version=?
                  AND on_hand_quantity>=? AND reserved_quantity>=?
                """, quantity, quantity, balance.warehouseId(), balance.variantId(), balance.version(), quantity, quantity);
    }

    /** Marks a hold as fulfilled only if its remaining quantity is still exactly quantity. Returns rows changed. */
    public int fulfilHold(long holdId, int quantity) {
        return jdbc.update("""
                UPDATE inventory_reservations SET fulfilled_quantity=fulfilled_quantity+?
                WHERE id=? AND remaining_quantity=?
                """, quantity, holdId, quantity);
    }

    public void insertShipmentItem(long shipmentId, long orderId, long orderItemId, int quantity) {
        jdbc.update("INSERT INTO shipment_items(shipment_id,order_id,order_item_id,quantity) VALUES(?,?,?,?)",
                shipmentId, orderId, orderItemId, quantity);
    }

    public void insertShipmentMovement(Hold hold, int quantity, long shipmentId, String reason, long actor, LocalDateTime now) {
        jdbc.update("""
                INSERT INTO inventory_movements(warehouse_id,variant_id,order_item_id,movement_type,
                    quantity_delta,reference_code,idempotency_key,reason,performed_by,created_at)
                VALUES(?,?,?,'SHIPMENT',?,?,?,?,?,?)
                """, hold.warehouseId(), hold.variantId(), hold.itemId(), -quantity,
                "SHIP-" + shipmentId, "dispatch:" + shipmentId + ":" + hold.id(), reason, actor, now);
    }

    public boolean trackingInUse(String carrier, String trackingNumber) {
        return !jdbc.queryForList("SELECT id FROM shipments WHERE carrier=? AND tracking_number=?",
                Long.class, carrier, trackingNumber).isEmpty();
    }

    /**
     * Inserts an IN_TRANSIT shipment and returns its id. Throws DataIntegrityViolationException
     * when the tracking number or idempotency key is already taken.
     */
    public long insertShipment(long orderId, OrderDispatchRequest request, String key, LocalDateTime now, boolean installationRequired) {
        String note = request.note() == null ? "" : request.note().trim();
        var holder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO shipments(order_id,warehouse_id,carrier,tracking_number,status,
                        shipped_at,note,idempotency_key,installation_required,installation_status,created_at,updated_at)
                    VALUES(?,?,?,?,'IN_TRANSIT',?,?,?,?,?,?,?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, orderId);
            statement.setLong(2, request.warehouseId());
            statement.setString(3, request.carrier().trim());
            statement.setString(4, request.trackingNumber().trim());
            statement.setObject(5, now);
            statement.setString(6, note);
            statement.setString(7, key);
            statement.setBoolean(8, installationRequired);
            statement.setString(9, installationRequired ? "PENDING" : "NOT_REQUIRED");
            statement.setObject(10, now);
            statement.setObject(11, now);
            return statement;
        }, holder);
        return holder.getKey().longValue();
    }

    public Optional<PriorShipment> findShipmentByKey(String key) {
        return jdbc.query("SELECT id,order_id,warehouse_id,carrier,tracking_number,COALESCE(note,'') FROM shipments WHERE idempotency_key=?",
                (rs, row) -> new PriorShipment(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getString(4),
                        rs.getString(5), rs.getString(6)), key).stream().findFirst();
    }

    public Optional<ShipmentRow> findShipment(long shipmentId) {
        return jdbc.query("""
                SELECT s.id,s.order_id,s.warehouse_id,s.status,s.carrier,s.tracking_number
                FROM shipments s WHERE s.id=?
                """, (rs, row) -> new ShipmentRow(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                rs.getString(4), rs.getString(5), rs.getString(6)), shipmentId).stream().findFirst();
    }

    public List<DispatchItem> findShipmentItems(long shipmentId) {
        return jdbc.query("""
                SELECT si.order_item_id,oi.sku,si.quantity FROM shipment_items si
                JOIN order_items oi ON oi.id=si.order_item_id WHERE si.shipment_id=? ORDER BY si.order_item_id
                """, (rs, row) -> new DispatchItem(rs.getLong(1), rs.getString(2), rs.getInt(3)), shipmentId);
    }
}
