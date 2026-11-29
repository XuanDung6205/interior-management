package org.example.eshop.commerce.payment;

import org.example.eshop.commerce.common.CommerceException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class SePayGatewayController {
    private final PaymentQueryService queries;
    private final SePayGatewayPayments payments;
    private final SePayGatewayService service;
    private final SePayGatewaySettings settings;

    public SePayGatewayController(PaymentQueryService queries, SePayGatewayPayments payments, SePayGatewayService service, SePayGatewaySettings settings) {
        this.queries = queries;
        this.payments = payments;
        this.service = service;
        this.settings = settings;
    }

    @GetMapping("/api/payments/sepay-gateway/config")
    public Object config() {
        return settings.publicView();
    }

    /** The signed form for one pending gateway payment of the signed-in buyer's own order. */
    @GetMapping("/api/orders/{order}/payments/{id}/gateway/checkout")
    public ResponseEntity<Object> checkout(@PathVariable long order, @PathVariable long id, @RequestParam String channel) {
        var summary = queries.customer(order);
        var payment = item(summary, id);
        if (!(payment.get("gateway") instanceof Map<?, ?> gateway) || !Boolean.TRUE.equals(gateway.get("payable")))
            throw CommerceException.conflict("ONLINE_PAYMENT_UNAVAILABLE", "Khoản thanh toán không còn chờ hoặc chưa bật thanh toán online.");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(payments.form(order, summary.get("orderNumber").toString(), id,
                new BigDecimal(payment.get("amount").toString()), channel));
    }

    @PostMapping("/api/orders/{order}/payments/{id}/gateway/verify")
    public Object verify(@PathVariable long order, @PathVariable long id) {
        item(queries.customer(order), id);
        var result = service.verify(id);
        return with(queries.customer(order), result);
    }

    @PostMapping("/api/admin/payments/{id}/gateway/verify")
    public Object staffVerify(@PathVariable long id) {
        queries.staff(id);
        var result = service.verify(id);
        return with(queries.staff(id), result);
    }

    private static Map<?, ?> item(Map<String, Object> summary, long id) {
        return ((List<?>) summary.get("items")).stream().map(p -> (Map<?, ?>) p).filter(p -> ((Number) p.get("id")).longValue() == id)
                .findFirst().orElseThrow(() -> CommerceException.notFound("Không tìm thấy khoản thanh toán."));
    }

    private static Map<String, Object> with(Map<String, Object> summary, SePayGatewayCollection.Result result) {
        var response = new LinkedHashMap<>(summary);
        response.put("verification", Map.of("result", result.name()));
        return response;
    }
}
