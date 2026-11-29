package org.example.eshop.commerce.payment;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class SePayGatewayUnitTest {
    static final String MERCHANT = "SP-TEST-UNIT0001", SECRET = "spsk_test_unitOnlySecretValue123";

    @Test void signatureIsBase64HmacOverNameValuePairsInSubmitOrder() {
        var fields = new LinkedHashMap<String, String>();
        fields.put("merchant", "M");
        fields.put("operation", "PURCHASE");
        fields.put("order_amount", "100000");
        // echo -n "merchant=M,operation=PURCHASE,order_amount=100000" | openssl dgst -sha256 -hmac k -binary | base64
        assertEquals("6Uo/hDFQgtY/dkh6g1SrATLmjhd9bIF/zzgeMLNvGfE=", SePayGatewaySignature.sign(fields, "k"));
    }

    @Test void onlySandboxCredentialsEnableTheGateway() {
        assertTrue(new SePayGatewaySettings(true, MERCHANT, SECRET, "").enabled());
        assertThrows(IllegalStateException.class, () -> new SePayGatewaySettings(true, "SP-LIVE-ABC", SECRET, ""));
        assertThrows(IllegalStateException.class, () -> new SePayGatewaySettings(true, MERCHANT, "spsk_live_abcdef", ""));
        assertThrows(IllegalStateException.class, () -> new SePayGatewaySettings(true, MERCHANT, "", ""));
        assertFalse(new SePayGatewaySettings(false, "", "", "").enabled());
    }

    @Test void returnAddressIsUsedOnlyWhenPublicHttps() {
        assertEquals("", new SePayGatewaySettings(true, MERCHANT, SECRET, "http://127.0.0.1:8086").returnBase());
        assertEquals("", new SePayGatewaySettings(true, MERCHANT, SECRET, "https://localhost:8086").returnBase());
        assertEquals("", new SePayGatewaySettings(true, MERCHANT, SECRET, "http://shop.example.com").returnBase());
        assertEquals("https://shop.example.com", new SePayGatewaySettings(true, MERCHANT, SECRET, "https://shop.example.com/").returnBase());
    }

    private static SePayGatewayClient client(HttpServer server) {
        return new SePayGatewayClient(HttpClient.newHttpClient(), new ObjectMapper(),
                new SePayGatewaySettings(true, MERCHANT, SECRET, ""),
                URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/"), Duration.ofSeconds(3));
    }

    private static HttpServer serve(int status, String body, AtomicReference<String> seen) throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            if (seen != null) seen.set(exchange.getRequestURI().getPath() + " " + exchange.getRequestHeaders().getFirst("Authorization"));
            var bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return server;
    }

    @Test void readsAnOrderWithBasicAuthentication() throws Exception {
        var seen = new AtomicReference<String>();
        var server = serve(200, """
                {"data":{"order_invoice_number":"NN-1-7","order_status":"CAPTURED","order_amount":"100000.00","order_currency":"VND",
                 "transactions":[{"id":"a2cf58f4-ebaa-11f1-8895-0afffe87053b","payment_method":"CARD","transaction_type":"PAYMENT",
                 "transaction_amount":"100000","transaction_currency":"VND","transaction_status":"APPROVED","card_brand":"VISA"}]}}""", seen);
        try {
            var order = client(server).order("NN-1-7").orElseThrow();
            assertEquals("CAPTURED", order.status());
            assertEquals(0, order.amount().compareTo(new java.math.BigDecimal("100000")));
            assertEquals("a2cf58f4-ebaa-11f1-8895-0afffe87053b", order.transactions().get(0).id());
            assertEquals("APPROVED", order.transactions().get(0).status());
            String basic = java.util.Base64.getEncoder().encodeToString((MERCHANT + ":" + SECRET).getBytes(StandardCharsets.UTF_8));
            assertEquals("/v1/order/detail/NN-1-7 Basic " + basic, seen.get());
        } finally { server.stop(0); }
    }

    @Test void unknownOrderIsEmptyAndProviderFailuresThrow() throws Exception {
        var missing = serve(404, "{\"status\":404}", null);
        try { assertTrue(client(missing).order("NN-1-8").isEmpty()); } finally { missing.stop(0); }
        for (var broken : new Object[][]{{500, "{}"}, {200, "not json"}, {200, "{\"data\":{}}"}, {200, "x".repeat(70000)}}) {
            var server = serve((Integer) broken[0], (String) broken[1], null);
            try {
                var error = assertThrows(org.example.eshop.commerce.common.CommerceException.class, () -> client(server).order("NN-1-9"));
                assertFalse(error.getMessage().contains(SECRET));
            } finally { server.stop(0); }
        }
    }
}
