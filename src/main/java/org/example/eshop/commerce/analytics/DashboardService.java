package org.example.eshop.commerce.analytics;

import org.example.eshop.commerce.cache.CommerceReadCache;
import org.example.eshop.commerce.common.CommerceException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// Tổng hợp số liệu quản trị chỉ đọc (không sửa bảng đơn hàng/kho/thanh toán của các module khác)
@Service
@Transactional(readOnly = true)
public class DashboardService {
    private static final int LOW_STOCK_THRESHOLD = 5;
    private static final Duration SUMMARY_CACHE_TTL = Duration.ofMinutes(2);

    private final DashboardRepository dashboard;
    private final Clock clock;
    private final CommerceReadCache cache;

    public DashboardService(DashboardRepository dashboard, Clock clock, CommerceReadCache cache) {
        this.dashboard = dashboard;
        this.clock = clock;
        this.cache = cache;
    }

    public record RevenueStats(String grossCollected, String totalRefunded, String netRevenue, String currency) {}

    public record TopProductRow(long productId, String productName, long unitsSold, String grossMerchandise) {}

    public record LowStockRow(
            long warehouseId, String warehouseCode, long variantId, String sku,
            String productName, String variantName, int availableQuantity) {}

    public record DashboardSummary(
            int days, String fromUtc, String toUtc,
            RevenueStats revenue,
            long totalOrders,
            Map<String, Long> ordersByStatus,
            List<TopProductRow> topProducts,
            List<LowStockRow> lowStockVariants,
            Map<String, Long> funnel,
            CommerceReadCache.CacheStats cacheStats) {}

    // Trả toàn bộ số liệu tổng quan trong khoảng days ngày gần nhất (cache 2 phút, thống kê cache luôn lấy mới)
    public DashboardSummary summary(int days) {
        if (days < 1 || days > 365) {
            throw CommerceException.badRequest("INVALID_RANGE", "Khoảng thống kê phải từ 1 đến 365 ngày.");
        }
        DashboardSummary cached = cache.getOrLoad(CommerceReadCache.DASHBOARD, "days:" + days, SUMMARY_CACHE_TTL,
                DashboardSummary.class, () -> loadSummary(days));
        return new DashboardSummary(
                cached.days(), cached.fromUtc(), cached.toUtc(), cached.revenue(),
                cached.totalOrders(), cached.ordersByStatus(), cached.topProducts(),
                cached.lowStockVariants(), cached.funnel(), cache.stats());
    }

    // Xóa toàn bộ cache đọc theo yêu cầu của nhân viên/admin (hữu ích khi kiểm thử cold vs warm cache)
    public CommerceReadCache.CacheStats clearCache() {
        cache.clearAll();
        return cache.stats();
    }

    private DashboardSummary loadSummary(int days) {
        LocalDateTime to = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        LocalDateTime from = to.minusDays(days);

        // Doanh thu ròng chỉ tính trên khoản thu SUCCEEDED trừ khoản hoàn SUCCEEDED, không cộng đơn chưa thu
        BigDecimal grossCollected = dashboard.sumCollected(from, to);
        BigDecimal totalRefunded = dashboard.sumRefunded(from, to);

        BigDecimal gross = grossCollected == null ? BigDecimal.ZERO : grossCollected;
        BigDecimal refunded = totalRefunded == null ? BigDecimal.ZERO : totalRefunded;
        BigDecimal net = gross.subtract(refunded);
        var revenue = new RevenueStats(money(gross), money(refunded), money(net), "VND");

        // Đếm số đơn theo từng trạng thái trong khoảng thời gian
        var ordersByStatus = new LinkedHashMap<String, Long>();
        for (String st : List.of("PENDING_CONFIRMATION", "CONFIRMED", "PROCESSING", "COMPLETED", "CANCELLED")) {
            ordersByStatus.put(st, 0L);
        }
        long totalOrders = 0;
        var statusRows = dashboard.countOrdersByStatus(from, to);
        for (var row : statusRows) {
            String st = String.valueOf(row.get("status"));
            long cnt = ((Number) row.get("cnt")).longValue();
            ordersByStatus.put(st, cnt);
            totalOrders += cnt;
        }

        // Top 5 sản phẩm bán chạy (bỏ qua đơn đã hủy)
        var topProducts = dashboard.findTopProducts(from, to, (rs, row) -> new TopProductRow(
                rs.getLong("product_id"),
                rs.getString("product_name"),
                rs.getLong("units_sold"),
                money(rs.getBigDecimal("gross_merchandise"))));

        // Danh sách biến thể đang kinh doanh có tồn khả dụng thấp để kho chủ động nhập thêm
        var lowStock = dashboard.findLowStock(LOW_STOCK_THRESHOLD, (rs, row) -> new LowStockRow(
                rs.getLong("warehouse_id"),
                rs.getString("warehouse_code"),
                rs.getLong("variant_id"),
                rs.getString("sku"),
                rs.getString("product_name"),
                rs.getString("variant_name"),
                rs.getInt("available_quantity")));

        // Phễu hành vi từ tracking_events (tách rõ lượt bấm client và sự kiện xác nhận từ server)
        var funnel = new LinkedHashMap<String, Long>();
        for (String step : List.of("PAGE_VIEW", "PRODUCT_VIEW", "SEARCH", "FILTER", "ADD_TO_CART_CLICK",
                "ADD_TO_CART", "CHECKOUT_START", "ORDER_PLACED")) {
            funnel.put(step, 0L);
        }
        var funnelRows = dashboard.countFunnelEvents(from, to);
        for (var row : funnelRows) {
            funnel.put(String.valueOf(row.get("event_type")), ((Number) row.get("cnt")).longValue());
        }

        return new DashboardSummary(
                days,
                from.atOffset(ZoneOffset.UTC).toString(),
                to.atOffset(ZoneOffset.UTC).toString(),
                revenue,
                totalOrders,
                ordersByStatus,
                topProducts,
                lowStock,
                funnel,
                cache.stats());
    }

    private static String money(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
