package org.example.eshop.commerce.promotion;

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

    private final CouponUsageRepository usage;
    private final Clock clock;

    public CouponOffers(CouponUsageRepository usage, Clock clock) {
        this.usage = usage;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Offer> forCustomer(long userId) {
        return usage.findAvailableOffers(userId, LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
    }
}
