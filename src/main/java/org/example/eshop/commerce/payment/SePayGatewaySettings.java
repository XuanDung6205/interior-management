package org.example.eshop.commerce.payment;

import org.example.eshop.commerce.common.CommerceException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.net.URI;
import java.util.Locale;
import java.util.Map;

/** SePay Payment Gateway (hosted page for card, QR and NAPAS QR), sandbox only. Never serialize this object or its secret. */
@Component
public class SePayGatewaySettings {
    public static final String PROVIDER = "SEPAY_PG_SANDBOX";
    /** Buttons on the order payment page, in display order; values are SePay's payment_method codes. */
    public static final java.util.List<String> CHANNELS = java.util.List.of("CARD", "BANK_TRANSFER", "NAPAS_BANK_TRANSFER");
    public static final String CHECKOUT_URL = "https://pay-sandbox.sepay.vn/v1/checkout/init";
    private final boolean enabled;
    private final String merchant, secret, returnBase;

    public SePayGatewaySettings(@Value("${commerce.payments.sepay-pg.enabled:false}") boolean enabled,
            @Value("${commerce.payments.sepay-pg.merchant-id:}") String merchant,
            @Value("${commerce.payments.sepay-pg.secret-key:}") String secret,
            @Value("${commerce.payments.sepay-pg.return-url:}") String returnUrl) {
        this.enabled = enabled;
        this.merchant = merchant;
        this.secret = secret;
        this.returnBase = publicBase(returnUrl);
        if (enabled && (!merchant.matches("SP-TEST-[A-Za-z0-9-]{4,60}") || !secret.matches("spsk_test_[A-Za-z0-9]{10,200}")))
            throw new IllegalStateException("SePay gateway needs a sandbox merchant ID (SP-TEST-…) and secret key (spsk_test_…). Check private environment settings.");
    }

    /** SePay's firewall refuses local return addresses, so only a public https site is sent back to. */
    private static String publicBase(String value) {
        if (value == null || value.isBlank()) return "";
        try {
            var uri = URI.create(value.trim());
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || !host.contains(".") || host.equals("127.0.0.1")
                    || host.endsWith(".localhost") || host.matches("[0-9.]+") || uri.getUserInfo() != null
                    || uri.getQuery() != null || uri.getFragment() != null) return "";
            return value.trim().replaceAll("/+$", "");
        } catch (IllegalArgumentException invalid) {
            return "";
        }
    }

    public boolean enabled() { return enabled; }
    String merchant() { return merchant; }
    String secret() { return secret; }
    String returnBase() { return returnBase; }
    public Map<String, Object> publicView() { return Map.of("enabled", enabled, "environment", "SANDBOX", "channels", CHANNELS); }
    public void requireEnabled() {
        if (!enabled) throw CommerceException.conflict("ONLINE_NOT_CONFIGURED", "Chưa bật thanh toán online SePay Sandbox.");
    }
    public void validateAmount(BigDecimal amount) {
        requireEnabled();
        if (amount.stripTrailingZeros().scale() > 0 || amount.compareTo(new BigDecimal("1000")) < 0 || amount.compareTo(new BigDecimal("499000000")) > 0)
            throw CommerceException.conflict("ONLINE_AMOUNT_UNSUPPORTED", "Thanh toán online cần số tiền nguyên từ 1.000 đến 499.000.000 VND. Vui lòng chọn phương thức khác.");
    }
}
