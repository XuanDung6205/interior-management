package org.example.eshop.commerce.order;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Read-only payment and fulfilment evidence used to decide whether an order can be completed.
 * Joins the caller's transaction; lifecycle callers hold the order lock while reading it.
 */
@Repository
public class OrderEvidenceRepository {
    public record Header(BigDecimal grandTotal, boolean assemblyRequested) {}
    public record Line(long id, String sku, int quantity, boolean assemblyRequired) {}
    public record Allocation(long shipmentId, long lineId, int quantity) {}
    public record ReservationEvidence(BigDecimal fulfilled, BigDecimal remaining) {}
    public record Shipment(long id, String status, boolean deliveredAt, boolean installationRequired,
                           String installationStatus, boolean installationCompletedAt, boolean installer) {
        boolean delivered() { return "DELIVERED".equals(status) && deliveredAt; }
        boolean installed() { return installationRequired && "COMPLETED".equals(installationStatus) && installationCompletedAt && installer; }
    }

    private final JdbcTemplate jdbc;

    public OrderEvidenceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Header> findHeader(long orderId) {
        return jdbc.query("SELECT grand_total,assembly_requested FROM orders WHERE id=?",
                (rs, row) -> new Header(rs.getBigDecimal("grand_total"), rs.getBoolean("assembly_requested")), orderId)
                .stream().findFirst();
    }

    public List<Line> findLines(long orderId) {
        return jdbc.query("SELECT id,sku,quantity,assembly_required FROM order_items WHERE order_id=? ORDER BY id",
                (rs, row) -> new Line(rs.getLong("id"), rs.getString("sku"), rs.getInt("quantity"), rs.getBoolean("assembly_required")), orderId);
    }

    /** Successful payments minus refunds that are pending or done. */
    public BigDecimal netCollected(long orderId) {
        return jdbc.queryForObject("""
            SELECT COALESCE((SELECT SUM(amount) FROM payments WHERE order_id=? AND status='SUCCEEDED'),0)
                 - COALESCE((SELECT SUM(amount) FROM refunds WHERE order_id=? AND status IN ('PENDING','SUCCEEDED')),0)
            """, BigDecimal.class, orderId, orderId);
    }

    /** Shipments that were not cancelled, in id order. */
    public List<Shipment> findShipments(long orderId) {
        return jdbc.query("""
            SELECT id,status,delivered_at,installation_required,installation_status,
                   installation_completed_at,installation_staff_id
            FROM shipments WHERE order_id=? AND status<>'CANCELLED' ORDER BY id
            """, (rs, row) -> new Shipment(rs.getLong("id"), rs.getString("status"), rs.getTimestamp("delivered_at") != null,
                rs.getBoolean("installation_required"), rs.getString("installation_status"),
                rs.getTimestamp("installation_completed_at") != null, rs.getObject("installation_staff_id") != null), orderId);
    }

    public List<Allocation> findAllocations(long orderId) {
        return jdbc.query("""
            SELECT shipment_id,order_item_id,quantity FROM shipment_items
            WHERE order_id=? ORDER BY shipment_id,order_item_id,id
            """, (rs, row) -> new Allocation(rs.getLong("shipment_id"), rs.getLong("order_item_id"), rs.getInt("quantity")), orderId);
    }

    /** Fulfilled and still-held quantities per order item. */
    public Map<Long, ReservationEvidence> findReservations(long orderId) {
        var reservations = new LinkedHashMap<Long, ReservationEvidence>();
        jdbc.query("""
            SELECT r.order_item_id,SUM(r.fulfilled_quantity) AS fulfilled,SUM(r.remaining_quantity) AS remaining
            FROM inventory_reservations r JOIN order_items i ON i.id=r.order_item_id
            WHERE i.order_id=? GROUP BY r.order_item_id
            """, rs -> {
                reservations.put(rs.getLong("order_item_id"), new ReservationEvidence(rs.getBigDecimal("fulfilled"), rs.getBigDecimal("remaining")));
            }, orderId);
        return reservations;
    }

    /** Sum of SHIPMENT stock movements per order item (negative when stock left). */
    public Map<Long, BigDecimal> findShipmentMovements(long orderId) {
        var movements = new LinkedHashMap<Long, BigDecimal>();
        jdbc.query("""
            SELECT m.order_item_id,SUM(m.quantity_delta) AS quantity
            FROM inventory_movements m JOIN order_items i ON i.id=m.order_item_id
            WHERE i.order_id=? AND m.movement_type='SHIPMENT' GROUP BY m.order_item_id
            """, rs -> { movements.put(rs.getLong("order_item_id"), rs.getBigDecimal("quantity")); }, orderId);
        return movements;
    }
}
