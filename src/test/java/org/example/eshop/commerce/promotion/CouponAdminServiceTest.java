package org.example.eshop.commerce.promotion;

import org.example.eshop.commerce.common.CommerceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CouponAdminServiceTest {
    private CouponRepository coupons;
    private CouponUsageRepository usage;
    private CouponAdminService service;
    private CouponEntity coupon;

    @BeforeEach void setUp() {
        coupons = mock(CouponRepository.class);
        usage = mock(CouponUsageRepository.class);
        var clock = Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC);
        service = new CouponAdminService(coupons, usage, clock, new CouponCalculator(clock));
        coupon = new CouponEntity();
        coupon.setId(9L);
        coupon.setCode("NEPNHA10");
        when(coupons.lockById(9L)).thenReturn(Optional.of(coupon));
        when(coupons.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
    }

    @Test void usedCouponCannotBeDeleted() {
        when(usage.usageCount(9L)).thenReturn(1L);
        var error = assertThrows(CommerceException.class, () -> service.delete(9L));
        assertEquals("COUPON_IN_USE", error.getCode());
        verify(coupons, never()).delete(any());
    }

    @Test void unusedCouponIsDeleted() {
        when(usage.usageCount(9L)).thenReturn(0L);
        service.delete(9L);
        verify(coupons).delete(coupon);
    }

    @Test void usedCouponCannotChangeItsCode() {
        when(usage.usageCount(9L)).thenReturn(2L);
        var body = new ObjectMapper().readTree("{\"code\":\"KHAC\"}");
        var error = assertThrows(CommerceException.class, () -> service.patch(9L, body));
        assertEquals("COUPON_IN_USE", error.getCode());
    }
}
