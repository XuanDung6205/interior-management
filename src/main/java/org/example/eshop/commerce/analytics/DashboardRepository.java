package org.example.eshop.commerce.analytics;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Read-only reporting queries for the dashboard. Time ranges are [from, to) in UTC. */
@Repository
public class DashboardRepository {
    private final JdbcTemplate jdbc;

    public DashboardRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Successful payments only; unpaid orders are not revenue. */
    public BigDecimal sumCollected(LocalDateTime from, LocalDateTime to) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(amount), 0)
                FROM payments
                WHERE status = 'SUCCEEDED' AND COALESCE(paid_at, updated_at) >= ?
                  AND COALESCE(paid_at, updated_at) < ?
                """, BigDecimal.class, from, to);
    }

    public BigDecimal sumRefunded(LocalDateTime from, LocalDateTime to) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(amount), 0)
                FROM refunds
                WHERE status = 'SUCCEEDED' AND COALESCE(completed_at, updated_at) >= ?
                  AND COALESCE(completed_at, updated_at) < ?
                """, BigDecimal.class, from, to);
    }

    /** Keys status, cnt. */
    public List<Map<String,Object>> countOrdersByStatus(LocalDateTime from, LocalDateTime to) {
        return jdbc.queryForList("""
                SELECT status, COUNT(*) AS cnt
                FROM orders
                WHERE placed_at >= ? AND placed_at < ?
                GROUP BY status
                """, from, to);
    }

    /** Five best sellers, cancelled orders excluded. */
    public <T> List<T> findTopProducts(LocalDateTime from, LocalDateTime to, RowMapper<T> mapper) {
        return jdbc.query("""
                SELECT oi.product_id, oi.product_name,
                       SUM(oi.quantity) AS units_sold,
                       SUM(oi.line_total) AS gross_merchandise
                FROM order_items oi
                JOIN orders o ON o.id = oi.order_id
                WHERE o.placed_at >= ? AND o.placed_at < ? AND o.status <> 'CANCELLED'
                GROUP BY oi.product_id, oi.product_name
                ORDER BY units_sold DESC, gross_merchandise DESC
                LIMIT 5
                """, mapper, from, to);
    }

    /** Up to ten active SKUs at or below the threshold. */
    public <T> List<T> findLowStock(int threshold, RowMapper<T> mapper) {
        return jdbc.query("""
                SELECT ib.warehouse_id, w.code AS warehouse_code, ib.variant_id, v.sku,
                       p.name AS product_name, v.name AS variant_name, ib.available_quantity
                FROM inventory_balances ib
                JOIN warehouses w ON w.id = ib.warehouse_id
                JOIN product_variants v ON v.id = ib.variant_id
                JOIN products p ON p.id = v.product_id
                WHERE w.is_active = TRUE AND v.status = 'ACTIVE' AND p.status = 'ACTIVE'
                  AND ib.available_quantity <= ?
                ORDER BY ib.available_quantity ASC, ib.variant_id ASC
                LIMIT 10
                """, mapper, threshold);
    }

    /** Keys event_type, cnt. */
    public List<Map<String,Object>> countFunnelEvents(LocalDateTime from, LocalDateTime to) {
        return jdbc.queryForList("""
                SELECT event_type, COUNT(*) AS cnt
                FROM tracking_events
                WHERE occurred_at >= ? AND occurred_at < ?
                  AND event_type IN ('PAGE_VIEW','PRODUCT_VIEW','SEARCH','FILTER','ADD_TO_CART_CLICK','ADD_TO_CART','CHECKOUT_START','ORDER_PLACED')
                GROUP BY event_type
                """, from, to);
    }
}
