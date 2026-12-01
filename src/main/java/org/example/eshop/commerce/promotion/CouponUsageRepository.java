package org.example.eshop.commerce.promotion;

import org.example.eshop.commerce.promotion.CouponOffers.Offer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Coupon queries that read orders and redemptions. RESERVED and APPLIED redemptions use a turn;
 * RELEASED ones are given back.
 */
@Repository
public class CouponUsageRepository {
    private final JdbcTemplate jdbc;

    public CouponUsageRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Orders plus redemptions in any status: more than zero means the coupon has history. */
    public long usageCount(long couponId) {
        return jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM orders WHERE coupon_id=?) + (SELECT COUNT(*) FROM coupon_redemptions WHERE coupon_id=?)", Long.class, couponId, couponId);
    }

    /** With lockForUpdate the coupon row stays locked until the transaction ends, serializing reservations. */
    public Optional<Long> findIdByCode(String code, boolean lockForUpdate) {
        return jdbc.query("SELECT id FROM coupons WHERE code=?" + (lockForUpdate ? " FOR UPDATE" : ""), (rs, n) -> rs.getLong(1), code)
                .stream().findFirst();
    }

    public long activeRedemptions(long couponId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM coupon_redemptions WHERE coupon_id=? AND status IN ('RESERVED','APPLIED')", Long.class, couponId);
    }

    public long activeRedemptions(long couponId, long userId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM coupon_redemptions WHERE coupon_id=? AND user_id=? AND status IN ('RESERVED','APPLIED')", Long.class, couponId, userId);
    }

    /** Active coupons this customer still has turns for, cheapest minimum first, at most 50. */
    public List<Offer> findAvailableOffers(long userId, LocalDateTime now) {
        return jdbc.query("""
                SELECT c.code,c.name,c.discount_type,c.discount_value,c.max_discount_amount,c.minimum_order_amount,c.ends_at
                FROM coupons c
                WHERE c.is_active=TRUE AND c.starts_at<=? AND c.ends_at>?
                  AND (c.total_usage_limit IS NULL OR c.total_usage_limit>(SELECT COUNT(*) FROM coupon_redemptions r
                       WHERE r.coupon_id=c.id AND r.status IN ('RESERVED','APPLIED')))
                  AND (c.per_user_limit IS NULL OR c.per_user_limit>(SELECT COUNT(*) FROM coupon_redemptions r
                       WHERE r.coupon_id=c.id AND r.user_id=? AND r.status IN ('RESERVED','APPLIED')))
                ORDER BY c.minimum_order_amount,c.code
                LIMIT 50
                """, (rs, row) -> new Offer(rs.getString("code"), rs.getString("name"), rs.getString("discount_type"),
                        rs.getBigDecimal("discount_value"), rs.getBigDecimal("max_discount_amount"),
                        rs.getBigDecimal("minimum_order_amount"), rs.getTimestamp("ends_at").toLocalDateTime()),
                now, now, userId);
    }
}
