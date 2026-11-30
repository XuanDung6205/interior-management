package org.example.eshop.commerce.promotion;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Coupons a signed-in customer could still apply. Only a hint for picking a code: checkout re-checks every rule
 * (dates, minimum amount, usage limits) under the coupon lock, so nothing here is relied on for the price.
 */
@Service
public class CouponOffers {
    /** Public fields only: no internal id and no usage limits or counts. */
    public record Offer(String code, String name, String discountType, BigDecimal discountValue,
                        BigDecimal maxDiscountAmount, BigDecimal minimumOrderAmount, LocalDateTime endsAt) {}

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public CouponOffers(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Offer> forCustomer(long userId) {
        var now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        // Same counting as checkout: RESERVED and APPLIED redemptions use a turn; RELEASED ones are given back.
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
