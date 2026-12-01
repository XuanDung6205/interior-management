package org.example.eshop.commerce.inventory;

import org.example.eshop.commerce.inventory.InventoryResponses.ShipmentView;
import org.example.eshop.commerce.notification.OrderNotifications;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** SQL for shipment status changes and returns. Methods named lock* must run inside the caller's transaction. */
@Repository
public class ShipmentLifecycleRepository {
    public record ShipmentRow(long id, long orderId, long warehouseId, String status) {}
    public record OrderOwner(long id, Long userId, String status, Long couponId) {}
    public record StatusChange(long shipmentId, String targetStatus, String reason) {}
    public record Line(long itemId, long variantId, int quantity) {}
    public record Balance(long variantId, int onHand, long version) {}

    private static final String VIEW_SELECT = """
            SELECT s.id,s.order_id,o.order_number,s.warehouse_id,w.code,s.carrier,s.tracking_number,
                   s.status,s.shipped_at,s.delivered_at,s.scheduled_from,s.scheduled_to,
                   s.installation_required,s.installation_status,s.installation_scheduled_at,
                   s.installation_staff_id,installer.full_name FROM shipments s
            JOIN orders o ON o.id=s.order_id JOIN warehouses w ON w.id=s.warehouse_id
            LEFT JOIN users installer ON installer.id=s.installation_staff_id
            """;

    private final JdbcTemplate jdbc;

    public ShipmentLifecycleRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static String utc(java.sql.Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime().atOffset(ZoneOffset.UTC).toString();
    }

    private static RowMapper<ShipmentView> viewMapper(boolean replayed) {
        return (rs, row) -> new ShipmentView(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getLong(4),
                rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8),
                utc(rs.getTimestamp(9)), utc(rs.getTimestamp(10)), utc(rs.getTimestamp(11)),
                utc(rs.getTimestamp(12)), rs.getBoolean(13), rs.getString(14),
                utc(rs.getTimestamp(15)), (Long) rs.getObject(16), rs.getString(17), replayed);
    }

    /** status null means every shipped status (IN_TRANSIT, FAILED, DELIVERED, RETURNED). */
    public long countShipments(String status) {
        Long total = status == null
                ? jdbc.queryForObject("SELECT COUNT(*) FROM shipments s" + statusFilter(null), Long.class)
                : jdbc.queryForObject("SELECT COUNT(*) FROM shipments s" + statusFilter(status), Long.class, status);
        return total == null ? 0 : total;
    }

    public List<ShipmentView> findShipments(String status, int size, long offset) {
        Object[] args = status == null ? new Object[]{size, offset} : new Object[]{status, size, offset};
        return jdbc.query(VIEW_SELECT + statusFilter(status) + " ORDER BY s.id DESC LIMIT ? OFFSET ?", viewMapper(false), args);
    }

    private static String statusFilter(String status) {
        return status == null ? " WHERE s.status IN ('IN_TRANSIT','FAILED','DELIVERED','RETURNED')" : " WHERE s.status=?";
    }

    public Optional<ShipmentView> findView(long id, boolean replayed) {
        return jdbc.query(VIEW_SELECT + " WHERE s.id=?", viewMapper(replayed), id).stream().findFirst();
    }

    /** Locks the user row; false when the user no longer exists. */
    public boolean lockUser(long userId) {
        return !jdbc.queryForList("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, userId).isEmpty();
    }

    public void lockCoupon(long couponId) {
        jdbc.queryForList("SELECT id FROM coupons WHERE id=? FOR UPDATE", Long.class, couponId);
    }

    public Optional<ShipmentRow> findShipment(long id, boolean lock) {
        return jdbc.query("SELECT id,order_id,warehouse_id,status FROM shipments WHERE id=?" + (lock ? " FOR UPDATE" : ""),
                (rs, row) -> new ShipmentRow(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getString(4)), id)
                .stream().findFirst();
    }

    public Optional<OrderOwner> findOwner(long orderId, boolean lock) {
        return jdbc.query("SELECT id,user_id,status,coupon_id FROM orders WHERE id=?" + (lock ? " FOR UPDATE" : ""),
                (rs, row) -> new OrderOwner(rs.getLong(1), (Long) rs.getObject(2), rs.getString(3), (Long) rs.getObject(4)), orderId)
                .stream().findFirst();
    }

    /** The earlier status change made with this idempotency key, read back from the audit log. */
    public Optional<StatusChange> findStatusChangeByKey(String key) {
        return jdbc.query("""
                SELECT CAST(entity_id AS UNSIGNED),
                    JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.status')),
                    JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.reason'))
                FROM audit_logs WHERE entity_type='SHIPMENT' AND action='SHIPMENT_STATUS' AND request_id=?
                """, (rs, row) -> new StatusChange(rs.getLong(1), rs.getString(2), rs.getString(3)), key)
                .stream().findFirst();
    }

    /** Changes status only if it is still fromStatus. Returns rows changed. */
    public int updateStatus(long shipmentId, String targetStatus, LocalDateTime deliveredAt, LocalDateTime now, String fromStatus) {
        return jdbc.update("""
                UPDATE shipments SET status=?,delivered_at=?,updated_at=? WHERE id=? AND status=?
                """, targetStatus, deliveredAt, now, shipmentId, fromStatus);
    }

    public void insertStatusAudit(long actor, long shipmentId, String fromStatus, String targetStatus,
                                  String reason, String key, LocalDateTime now) {
        jdbc.update("""
                INSERT INTO audit_logs(actor_user_id,action,entity_type,entity_id,before_data,after_data,request_id,created_at)
                VALUES(?,'SHIPMENT_STATUS','SHIPMENT',?,JSON_OBJECT('status',?),
                    JSON_OBJECT('status',?,'reason',?),?,?)
                """, actor, Long.toString(shipmentId), fromStatus, targetStatus, reason, key, now);
    }

    public void queueDeliveredNotification(Clock clock, long orderId, long shipmentId) {
        OrderNotifications.fromAudit(jdbc, clock, orderId, "shipment:" + shipmentId + ":delivered", "SHIPMENT_DELIVERED", Map.of());
    }

    public void lockAllWarehousesShared() {
        jdbc.query("SELECT id FROM warehouses ORDER BY id LOCK IN SHARE MODE", (rs, row) -> rs.getLong(1));
    }

    public List<Line> lockShipmentLines(long shipmentId) {
        return jdbc.query("""
                SELECT si.id,oi.variant_id,si.quantity FROM shipment_items si
                JOIN order_items oi ON oi.id=si.order_item_id
                WHERE si.shipment_id=? ORDER BY oi.variant_id,si.id FOR UPDATE
                """, (rs, row) -> new Line(rs.getLong(1), rs.getLong(2), rs.getInt(3)), shipmentId);
    }

    public Optional<Balance> lockBalance(long warehouseId, long variantId) {
        return jdbc.query("""
                SELECT variant_id,on_hand_quantity,version FROM inventory_balances
                WHERE warehouse_id=? AND variant_id=? FOR UPDATE
                """, (rs, row) -> new Balance(rs.getLong(1), rs.getInt(2), rs.getLong(3)),
                warehouseId, variantId).stream().findFirst();
    }

    /** Adds returned stock if the version is unchanged. Returns rows changed. */
    public int addOnHand(long warehouseId, long variantId, int quantity, long version) {
        return jdbc.update("""
                UPDATE inventory_balances SET on_hand_quantity=on_hand_quantity+?,version=version+1
                WHERE warehouse_id=? AND variant_id=? AND version=?
                """, quantity, warehouseId, variantId, version);
    }

    public void insertReturnMovement(long warehouseId, long shipmentId, Line line, long actor, LocalDateTime now) {
        jdbc.update("""
                INSERT INTO inventory_movements(warehouse_id,variant_id,order_item_id,movement_type,
                    quantity_delta,reference_code,idempotency_key,reason,performed_by,created_at)
                SELECT ?,oi.variant_id,si.order_item_id,'RETURN',?,?,?,?,?,?
                FROM shipment_items si JOIN order_items oi ON oi.id=si.order_item_id WHERE si.id=?
                """, warehouseId, line.quantity(), "SHIP-" + shipmentId,
                "shipreturn:" + shipmentId + ":" + line.itemId(), "Hàng giao thất bại hoàn về kho",
                actor, now, line.itemId());
    }
}
