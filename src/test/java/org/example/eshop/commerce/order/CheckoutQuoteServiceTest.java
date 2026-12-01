package org.example.eshop.commerce.order;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.order.CheckoutCartRepository.CartLine;
import org.example.eshop.commerce.payment.PaymentMethodRules;
import org.example.eshop.commerce.port.*;
import org.example.eshop.commerce.port.CheckoutAddressPort.Address;
import org.example.eshop.commerce.promotion.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CheckoutQuoteServiceTest {
    private static final long USER = 42L, CART = 3L, VARIANT = 11L, COUPON = 9L;
    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");
    private final Address address = new Address(null, null, "Nguyễn Văn A", "0901234567", null, "1 Lê Lợi", null,
            null, null, "Hồ Chí Minh", null, "VN", null, null);

    private CheckoutCartRepository carts;
    private CouponUsageRepository couponUsage;
    private CouponRepository coupons;
    private CheckoutQuoteService service;

    @BeforeEach void setUp() {
        carts = mock(CheckoutCartRepository.class);
        couponUsage = mock(CouponUsageRepository.class);
        coupons = mock(CouponRepository.class);
        var catalog = mock(CheckoutCatalogPort.class);
        var inventory = mock(InventoryPort.class);
        var calculator = mock(CouponCalculator.class);
        var methods = mock(PaymentMethodRules.class);
        when(methods.allowsNew("COD")).thenReturn(true);
        when(catalog.findProducts(Set.of(VARIANT))).thenReturn(Map.of(VARIANT, new CheckoutCatalogPort.Product(
                VARIANT, 1L, "SKU-11", "Bàn", "Nâu", null, null, null, null, 12, false, new BigDecimal("1000000.00"), true)));
        when(inventory.availableQuantities(Set.of(VARIANT))).thenReturn(Map.of(VARIANT, 5));
        when(calculator.discount(any(), any())).thenReturn(BigDecimal.ZERO);
        service = new CheckoutQuoteService(carts, couponUsage, mock(CurrentActorPort.class), catalog,
                mock(CheckoutAddressPort.class), inventory, coupons, calculator, new ObjectMapper(),
                Clock.fixed(NOW, ZoneOffset.UTC), new BigDecimal("50000.00"), new BigDecimal("10000000.00"), new BigDecimal("100000.00"));
        service.paymentMethods(methods);
    }

    private CheckoutRequest request(String coupon) {
        return new CheckoutRequest(CART, null, address, coupon, "COD", false, null, null);
    }

    private void activeCartWithOneItem() {
        when(carts.isActiveOwnedBy(CART, USER, LocalDateTime.ofInstant(NOW, ZoneOffset.UTC))).thenReturn(true);
        when(carts.lines(CART)).thenReturn(List.of(new CartLine(VARIANT, 1)));
    }

    @Test void cartOfAnotherUserOrExpiredCartIsRejected() {
        var error = assertThrows(CommerceException.class, () -> service.calculate(request(null), USER, false));
        assertEquals("CART_UNAVAILABLE", error.getCode());
    }

    @Test void emptyCartIsRejected() {
        when(carts.isActiveOwnedBy(CART, USER, LocalDateTime.ofInstant(NOW, ZoneOffset.UTC))).thenReturn(true);
        when(carts.lines(CART)).thenReturn(List.of());
        assertEquals("EMPTY_CART", assertThrows(CommerceException.class, () -> service.calculate(request(null), USER, false)).getCode());
    }

    @Test void unknownCouponIsRejected() {
        activeCartWithOneItem();
        when(couponUsage.findIdByCode("KHONGCO", false)).thenReturn(Optional.empty());
        assertEquals("COUPON_UNAVAILABLE", assertThrows(CommerceException.class, () -> service.calculate(request("khongco"), USER, false)).getCode());
    }

    @Test void couponUsedUpByThisCustomerIsRejected() {
        activeCartWithOneItem();
        var coupon = new CouponEntity();
        coupon.setPerUserLimit(1);
        when(couponUsage.findIdByCode("NEPNHA10", true)).thenReturn(Optional.of(COUPON));
        when(coupons.findById(COUPON)).thenReturn(Optional.of(coupon));
        when(couponUsage.activeRedemptions(COUPON)).thenReturn(1L);
        when(couponUsage.activeRedemptions(COUPON, USER)).thenReturn(1L);

        var error = assertThrows(CommerceException.class, () -> service.calculate(request("nepnha10"), USER, true));
        assertEquals("COUPON_LIMIT_REACHED", error.getCode());
    }

    @Test void validCartGetsShippingFeeBelowFreeShippingThreshold() {
        activeCartWithOneItem();
        var quote = service.calculate(request(null), USER, false).quote();
        assertEquals("1000000.00", quote.subtotal());
        assertEquals("50000.00", quote.shippingFee());
        assertEquals("1050000.00", quote.grandTotal());
    }
}
