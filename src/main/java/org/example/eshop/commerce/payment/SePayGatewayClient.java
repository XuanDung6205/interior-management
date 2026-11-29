package org.example.eshop.commerce.payment;

import org.example.eshop.commerce.common.CommerceException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Reads gateway orders. No redirects and a fixed sandbox host: test credentials only ever reach the sandbox. */
@Component
public class SePayGatewayClient {
    public record Transaction(String id, String type, String status, BigDecimal amount, String currency, String method, String cardBrand) {}
    public record GatewayOrder(String invoice, String status, BigDecimal amount, String currency, List<Transaction> transactions) {}

    private final HttpClient http;
    private final ObjectMapper mapper;
    private final SePayGatewaySettings settings;
    private final URI base;
    private final Duration timeout;

    @Autowired
    public SePayGatewayClient(SePayGatewaySettings settings, ObjectMapper mapper) {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build(),
                mapper, settings, URI.create("https://pgapi-sandbox.sepay.vn/v1/"), Duration.ofSeconds(5));
    }

    SePayGatewayClient(HttpClient http, ObjectMapper mapper, SePayGatewaySettings settings, URI base, Duration timeout) {
        this.http = http;
        this.mapper = mapper;
        this.settings = settings;
        this.base = base;
        this.timeout = timeout;
    }

    /** Empty means SePay has no order for this invoice yet (the buyer has not opened or submitted the page). */
    public Optional<GatewayOrder> order(String invoice) {
        settings.requireEnabled();
        String basic = Base64.getEncoder().encodeToString((settings.merchant() + ":" + settings.secret()).getBytes(StandardCharsets.UTF_8));
        try {
            var request = HttpRequest.newBuilder(base.resolve("order/detail/" + URLEncoder.encode(invoice, StandardCharsets.UTF_8)))
                    .timeout(timeout).header("Authorization", "Basic " + basic).header("Accept", "application/json")
                    .header("User-Agent", "InteriorManagement-Sandbox/1.0").GET().build();
            var future = http.sendAsync(request, info -> new SePayApiClient.LimitedBodySubscriber(65536));
            java.net.http.HttpResponse<byte[]> response;
            try {
                response = future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            } catch (TimeoutException | ExecutionException e) {
                future.cancel(true);
                throw unavailable();
            } catch (InterruptedException e) {
                future.cancel(true);
                throw e;
            }
            if (response.statusCode() == 404) return Optional.empty();
            if (response.statusCode() != 200) throw unavailable();
            JsonNode data = mapper.readTree(response.body()).path("data");
            if (!data.isObject() || data.path("order_invoice_number").asText("").isBlank() || data.path("order_status").asText("").isBlank())
                throw unavailable();
            var transactions = new ArrayList<Transaction>();
            for (var row : data.path("transactions")) {
                transactions.add(new Transaction(row.path("id").asText(""), row.path("transaction_type").asText(""),
                        row.path("transaction_status").asText(""), new BigDecimal(row.path("transaction_amount").asText("0")),
                        row.path("transaction_currency").asText(""), row.path("payment_method").asText(""), row.path("card_brand").asText("")));
            }
            return Optional.of(new GatewayOrder(data.path("order_invoice_number").asText(), data.path("order_status").asText(),
                    new BigDecimal(data.path("order_amount").asText()), data.path("order_currency").asText(""), List.copyOf(transactions)));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (IllegalArgumentException | tools.jackson.core.JacksonException e) {
            throw unavailable();
        }
    }

    private static CommerceException unavailable() {
        return CommerceException.conflict("ONLINE_API_UNAVAILABLE", "Không kiểm tra được giao dịch với SePay. Chưa thay đổi khoản thu; hãy thử lại sau.");
    }
}
