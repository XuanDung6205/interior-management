package org.example.eshop.commerce.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Gateway payment rows and the signed form the browser posts to SePay's hosted page. */
@Component
public class SePayGatewayPayments {
    private final PaymentRepository rows;
    private final SePayGatewaySettings settings;

    private final int ttlSeconds;

    public SePayGatewayPayments(PaymentRepository rows, SePayGatewaySettings settings,
            @Value("${commerce.payments.sepay-pg.payment-ttl-seconds:1800}") int ttlSeconds) {
        if (ttlSeconds < 60 || ttlSeconds > 86400)
            throw new IllegalStateException("Online payment TTL must be 60..86400 seconds.");
        this.rows = rows;
        this.settings = settings;
        this.ttlSeconds = ttlSeconds;
    }

    /** Caller owns the order transaction. */
    public long insert(long order, BigDecimal amount, String key, LocalDateTime now) {
        settings.validateAmount(amount);
        return rows.insertGatewayPayment(order, key, amount, now.plusSeconds(ttlSeconds), now.plusSeconds(60), now);
    }

    /** Order numbers are random, so invoices never collide between databases sharing one sandbox merchant. */
    static String invoice(String orderNumber, long payment) {
        return orderNumber + "-" + payment;
    }

    Map<String, Object> form(long order, String orderNumber, long payment, BigDecimal amount, String channel) {
        settings.validateAmount(amount);
        if (!SePayGatewaySettings.CHANNELS.contains(channel))
            throw org.example.eshop.commerce.common.CommerceException.invalid(Map.of("channel", "Chọn thẻ, quét mã QR hoặc QR NAPAS."));
        var signed = new LinkedHashMap<String, String>();
        signed.put("merchant", settings.merchant());
        signed.put("operation", "PURCHASE");
        signed.put("payment_method", channel);
        signed.put("order_invoice_number", invoice(orderNumber, payment));
        signed.put("order_amount", amount.toBigIntegerExact().toString());
        signed.put("currency", "VND");
        signed.put("order_description", "Don hang " + orderNumber);
        if (!settings.returnBase().isEmpty()) {
            String page = settings.returnBase() + "/orders/" + order + "/payments";
            signed.put("success_url", page);
            signed.put("error_url", page);
            signed.put("cancel_url", page);
        }
        var fields = new java.util.ArrayList<Map<String, String>>();
        signed.forEach((name, value) -> fields.add(Map.of("name", name, "value", value)));
        fields.add(Map.of("name", "signature", "value", SePayGatewaySignature.sign(signed, settings.secret())));
        return Map.of("action", SePayGatewaySettings.CHECKOUT_URL, "fields", List.copyOf(fields));
    }
}
