package org.example.eshop.commerce;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.payment.SePayGatewayClient;
import org.example.eshop.commerce.payment.SePayGatewayClient.GatewayOrder;
import org.example.eshop.commerce.payment.SePayGatewayClient.Transaction;
import org.example.eshop.commerce.security.CommercePrincipal;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.*;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;

/** Online payments on SePay's hosted sandbox page (card, QR, NAPAS QR), confirmed only by reading SePay's order API. */
@TestPropertySource(properties="commerce.jobs.enabled=false")
@SpringBootTest(classes=CommerceApplication.class,properties={"commerce.payments.bank.mode=DEMO","spring.datasource.hikari.transaction-isolation=TRANSACTION_READ_COMMITTED",
        "commerce.payments.sepay-pg.enabled=true","commerce.payments.sepay-pg.merchant-id=SP-TEST-UNIT0001","commerce.payments.sepay-pg.secret-key=spsk_test_unittestsecret0001"})
@ActiveProfiles("commerce")
@EnabledIfEnvironmentVariable(named="COMMERCE_TEST_DB_URL",matches=".*furniture_shop_test_.*")
class SePayGatewayIntegrationTest {
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){r.add("spring.datasource.url",()->System.getenv("COMMERCE_TEST_DB_URL"));r.add("spring.datasource.password",()->System.getenv("DB_PASSWORD"));r.add("spring.datasource.username",()->System.getenv().getOrDefault("DB_USERNAME","root"));}
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper mapper;
    @Autowired WebApplicationContext context;
    @MockitoBean SePayGatewayClient client;
    @Autowired org.example.eshop.commerce.payment.SePayGatewayService gateway;
    MockMvc mvc;
    final CommercePrincipal admin=new CommercePrincipal(101L,"admin","Admin",null,Set.of("ADMIN"));
    final CommercePrincipal customer=new CommercePrincipal(102L,"customer","Customer",null,Set.of("CUSTOMER"));
    final CommercePrincipal other=new CommercePrincipal(103L,"other","Other",null,Set.of("CUSTOMER"));
    final CommercePrincipal staff=new CommercePrincipal(104L,"staff","Staff",null,Set.of("STAFF"));
    @BeforeEach void setup(){
        assertTrue(db.queryForObject("SELECT DATABASE()",String.class).startsWith("furniture_shop_test_"));db.execute("DROP TRIGGER IF EXISTS commerce_payment_audit_fail");
        for(String t:List.of("audit_logs","refunds","payment_events","payments","shipment_items","shipments","inventory_movements","inventory_reservations","coupon_redemptions","order_status_history","order_addresses","order_items","orders","cart_items","carts","coupons","user_addresses","inventory_balances","product_images","variant_materials","product_variants","products","categories","user_roles","users"))db.update("DELETE FROM "+t);
        for(var actor:List.of(admin,customer,other,staff)){db.update("INSERT INTO users(id,username,email,password_hash,full_name) VALUES(?,?,?,?,?)",actor.id(),actor.getUsername(),actor.getUsername()+"@example.invalid","unused",actor.getUsername());db.update("INSERT INTO user_roles(user_id,role_id) SELECT ?,id FROM roles WHERE code=?",actor.id(),actor.roles().iterator().next());}
        db.update("INSERT INTO categories(id,name,slug) VALUES(1001,'Sofa','payment-sofa')");db.update("INSERT INTO products(id,category_id,name,slug,status) VALUES(1001,1001,'Sofa payment','payment-sofa','ACTIVE')");db.update("INSERT INTO product_variants(id,product_id,sku,variant_key,name,price) VALUES(1001,1001,'PAY-KEM','cream','Kem',1000000)");db.update("INSERT INTO inventory_balances(warehouse_id,variant_id,on_hand_quantity) SELECT id,1001,50 FROM warehouses WHERE code='MAIN'");
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    JsonNode json(MvcResult r)throws Exception{return mapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));}
    long order(CommercePrincipal buyer,String method)throws Exception{return order(buyer,method,2,null);}
    long order(CommercePrincipal buyer,String method,int quantity,String coupon)throws Exception{
        var cart=json(mvc.perform(post("/api/cart/items").with(user(buyer)).with(csrf()).contentType("application/json").content("{\"variantId\":1001,\"quantity\":"+quantity+"}")).andExpect(status().isOk()).andReturn());
        var body=new LinkedHashMap<String,Object>();body.put("cartId",cart.get("id").asLong());body.put("paymentMethod",method);body.put("couponCode",coupon);body.put("shippingAddress",Map.of("recipientName",buyer.getUsername(),"phone","0901234567","addressLine1","12 Test","provinceName","Hồ Chí Minh","countryCode","VN"));
        var q=json(mvc.perform(post("/api/checkout/quote").with(user(buyer)).with(csrf()).contentType("application/json").content(mapper.writeValueAsString(body))).andExpect(status().isOk()).andReturn());body.put("quoteFingerprint",q.get("quoteFingerprint").asText());
        return json(mvc.perform(post("/api/checkout/orders").with(user(buyer)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content(mapper.writeValueAsString(body))).andExpect(status().isCreated()).andReturn()).get("id").asLong();
    }
    long payment(long order){return db.queryForObject("SELECT id FROM payments WHERE order_id=? ORDER BY id DESC LIMIT 1",Long.class,order);}
    BigDecimal amount(long p){return db.queryForObject("SELECT amount FROM payments WHERE id=?",BigDecimal.class,p);}
    String paymentStatus(long p){return db.queryForObject("SELECT status FROM payments WHERE id=?",String.class,p);}
    String invoice(long order,long p){return db.queryForObject("SELECT order_number FROM orders WHERE id=?",String.class,order)+"-"+p;}
    int count(String sql,Object... args){return db.queryForObject(sql,Integer.class,args);}
    static final String TX="6b0bf0a1-ebac-11f1-8895-0afffe87053b";
    GatewayOrder captured(String invoice,BigDecimal amount,String method){
        return new GatewayOrder(invoice,"CAPTURED",amount,"VND",List.of(new Transaction(TX,"PAYMENT","APPROVED",amount,"VND",method,"")));
    }
    JsonNode verify(long order,long p,CommercePrincipal actor,int expected)throws Exception{
        return json(mvc.perform(post("/api/orders/"+order+"/payments/"+p+"/gateway/verify").with(user(actor)).with(csrf())).andExpect(status().is(expected)).andReturn());
    }
    MvcResult form(long order,long p,CommercePrincipal actor,String channel)throws Exception{
        return mvc.perform(get("/api/orders/"+order+"/payments/"+p+"/gateway/checkout").param("channel",channel).with(user(actor))).andReturn();
    }
    JsonNode quote(String method)throws Exception{
        var cart=json(mvc.perform(post("/api/cart/items").with(user(customer)).with(csrf()).contentType("application/json").content("{\"variantId\":1001,\"quantity\":1}")).andExpect(status().isOk()).andReturn());
        var body=new LinkedHashMap<String,Object>();body.put("cartId",cart.get("id").asLong());body.put("paymentMethod",method);body.put("shippingAddress",Map.of("recipientName","customer","phone","0901234567","addressLine1","12 Test","provinceName","Hồ Chí Minh","countryCode","VN"));
        return json(mvc.perform(post("/api/checkout/quote").with(user(customer)).with(csrf()).contentType("application/json").content(mapper.writeValueAsString(body))).andExpect(status().isBadRequest()).andReturn());
    }

    @Test void onlineCheckoutCreatesOneGatewayPaymentAndSignsAFormPerChannel()throws Exception{
        long order=order(customer,"ONLINE"),p=payment(order);
        assertEquals(Map.of("method","GATEWAY","provider","SEPAY_PG_SANDBOX","status","PENDING"),
                db.queryForMap("SELECT method,provider,status FROM payments WHERE id=?",p));
        var summary=json(mvc.perform(get("/api/orders/"+order+"/payments").with(user(customer))).andExpect(status().isOk()).andReturn());
        assertTrue(summary.at("/items/0/gateway/payable").asBoolean());
        assertFalse(summary.toString().contains("spsk_test_"),"secret must never reach the browser");
        for(String channel:List.of("CARD","BANK_TRANSFER","NAPAS_BANK_TRANSFER")){
            var r=form(order,p,customer,channel);
            assertEquals(200,r.getResponse().getStatus());
            assertTrue(r.getResponse().getHeader("Cache-Control").contains("no-store"));
            var body=json(r);var fields=new LinkedHashMap<String,String>();
            body.get("fields").forEach(f->fields.put(f.get("name").asText(),f.get("value").asText()));
            assertEquals("https://pay-sandbox.sepay.vn/v1/checkout/init",body.get("action").asText());
            assertEquals(channel,fields.get("payment_method"));
            assertEquals(invoice(order,p),fields.get("order_invoice_number"));
            assertEquals(amount(p).toBigIntegerExact().toString(),fields.get("order_amount"));
            assertFalse(fields.containsKey("success_url"),"local runs send no return address");
            assertFalse(fields.get("signature").isBlank());
            assertFalse(body.toString().contains("spsk_test_"));
        }
        assertEquals(400,form(order,p,customer,"CASH").getResponse().getStatus());
        assertEquals(404,form(order,p,other,"CARD").getResponse().getStatus());
        verifyNoInteractions(client);
    }

    @Test void onlyCapturedMatchingOrdersAreCollectedAndRepeatsCollectOnce()throws Exception{
        long order=order(customer,"ONLINE"),p=payment(order);BigDecimal amount=amount(p);
        when(client.order(anyString())).thenReturn(Optional.empty());
        assertEquals("PENDING",verify(order,p,customer,200).at("/verification/result").asText());
        when(client.order(anyString())).thenReturn(Optional.of(new GatewayOrder(invoice(order,p),"PENDING",amount,"VND",List.of())));
        assertEquals("PENDING",verify(order,p,customer,200).at("/verification/result").asText());
        when(client.order(anyString())).thenReturn(Optional.of(captured(invoice(order,p),amount.subtract(BigDecimal.ONE),"BANK_TRANSFER")));
        assertEquals("MISMATCH",verify(order,p,customer,200).at("/verification/result").asText());
        when(client.order(anyString())).thenReturn(Optional.of(captured(invoice(order,p)+"9",amount,"BANK_TRANSFER")));
        assertEquals("MISMATCH",verify(order,p,customer,200).at("/verification/result").asText());
        assertEquals("PENDING",paymentStatus(p));
        assertEquals(0,count("SELECT COUNT(*) FROM payment_events WHERE payment_id=?",p));

        when(client.order(anyString())).thenReturn(Optional.of(captured(invoice(order,p),amount,"BANK_TRANSFER")));
        var pool=Executors.newFixedThreadPool(4);
        try{
            var start=new CountDownLatch(1);var calls=new ArrayList<Future<Integer>>();
            for(int i=0;i<4;i++)calls.add(pool.submit(()->{start.await();return mvc.perform(post("/api/orders/"+order+"/payments/"+p+"/gateway/verify").with(user(customer)).with(csrf())).andReturn().getResponse().getStatus();}));
            start.countDown();
            for(var call:calls)assertEquals(200,call.get(30,TimeUnit.SECONDS));
        }finally{pool.shutdownNow();}
        assertEquals("CONFIRMED",verify(order,p,customer,200).at("/verification/result").asText());
        assertEquals("SUCCEEDED",paymentStatus(p));
        assertEquals(1,count("SELECT COUNT(*) FROM payment_events WHERE payment_id=? AND event_type='GATEWAY_PAYMENT'",p));
        assertEquals(1,count("SELECT COUNT(*) FROM audit_logs WHERE action='SEPAY_GATEWAY_CONFIRMED'"));
        assertEquals(0,count("SELECT COUNT(*) FROM refunds"));
        assertEquals("PG-"+TX,db.queryForObject("SELECT provider_transaction_id FROM payments WHERE id=?",String.class,p));
    }

    @Test void apiFailureChangesNothingAndStaffCanRetry()throws Exception{
        long order=order(customer,"ONLINE"),p=payment(order);
        when(client.order(anyString())).thenThrow(CommerceException.conflict("ONLINE_API_UNAVAILABLE","down"));
        assertEquals("ONLINE_API_UNAVAILABLE",verify(order,p,customer,409).get("code").asText());
        assertEquals("PENDING",paymentStatus(p));
        assertEquals("API_OR_PROCESSING_ERROR",db.queryForObject("SELECT sepay_last_check_result FROM payments WHERE id=?",String.class,p));
        reset(client);
        when(client.order(anyString())).thenReturn(Optional.of(captured(invoice(order,p),amount(p),"CARD")));
        mvc.perform(post("/api/orders/"+order+"/payments/"+p+"/gateway/verify").with(user(other)).with(csrf())).andExpect(status().isNotFound());
        assertEquals("PENDING",paymentStatus(p));
        var staffResult=json(mvc.perform(post("/api/admin/payments/"+p+"/gateway/verify").with(user(admin)).with(csrf())).andExpect(status().isOk()).andReturn());
        assertEquals("CONFIRMED",staffResult.at("/verification/result").asText());
        assertEquals("SUCCEEDED",paymentStatus(p));
    }

    @Test void moneyArrivingAfterCancellationCreatesExactlyOnePendingRefund()throws Exception{
        long order=order(customer,"ONLINE"),p=payment(order);BigDecimal amount=amount(p);
        mvc.perform(post("/api/orders/"+order+"/cancel").with(user(customer)).with(csrf()).contentType("application/json").content("{\"reason\":\"Đổi ý\"}")).andExpect(status().isOk());
        when(client.order(anyString())).thenReturn(Optional.of(captured(invoice(order,p),amount,"NAPAS_BANK_TRANSFER")));
        assertEquals("CONFIRMED",verify(order,p,customer,200).at("/verification/result").asText());
        assertEquals("CONFIRMED",verify(order,p,customer,200).at("/verification/result").asText());
        assertEquals("CANCELLED",db.queryForObject("SELECT status FROM orders WHERE id=?",String.class,order));
        assertEquals("SUCCEEDED",paymentStatus(p));
        assertEquals(1,count("SELECT COUNT(*) FROM refunds WHERE payment_id=? AND status='PENDING' AND provider='SEPAY_PG_SANDBOX'",p));
        assertEquals(0,db.queryForObject("SELECT amount FROM refunds WHERE payment_id=?",BigDecimal.class,p).compareTo(amount));
    }

    @Test void legacyMethodsAreRefusedForNewPaymentsAndCodIsNotAGatewayPayment()throws Exception{
        for(String method:List.of("BANK_TRANSFER","SEPAY","CARD"))
            assertTrue(quote(method).at("/fieldErrors/paymentMethod").isTextual(),method);
        long cod=order(customer,"COD"),p=payment(cod);
        assertEquals("ONLINE_PAYMENT_REQUIRED",verify(cod,p,customer,409).get("code").asText());
        verifyNoInteractions(client);
    }

    /** Moves a payment past its deadline and makes it due for the next background check. */
    void overdue(long p){db.update("UPDATE payments SET expires_at=TIMESTAMPADD(MINUTE,-1,UTC_TIMESTAMP(6)),sepay_next_check_at=NULL WHERE id=?",p);}
    String orderStatus(long order){return db.queryForObject("SELECT status FROM orders WHERE id=?",String.class,order);}
    int reserved(){return count("SELECT COALESCE(SUM(reserved_quantity),0) FROM inventory_balances WHERE variant_id=1001");}

    @Test void newOnlinePaymentGetsAThirtyMinuteDeadline()throws Exception{
        long order=order(customer,"ONLINE"),p=payment(order);
        assertEquals(1800,count("SELECT TIMESTAMPDIFF(SECOND,created_at,expires_at) FROM payments WHERE id=?",p));
        var summary=json(mvc.perform(get("/api/orders/"+order+"/payments").with(user(customer))).andExpect(status().isOk()).andReturn());
        assertFalse(summary.at("/items/0/expiresAt").isNull());
        assertTrue(summary.at("/items/0/gateway/payable").asBoolean());
    }

    @Test void jobCancelsAnOverdueOnlineOrderOnlyWhenSePayShowsNoPayment()throws Exception{
        long none=order(customer,"ONLINE"),unopened=payment(none),opened=order(customer,"ONLINE"),abandoned=payment(opened);
        overdue(unopened);overdue(abandoned);
        String openedInvoice=invoice(opened,abandoned);BigDecimal amount=amount(abandoned);
        when(client.order(anyString())).thenAnswer(call->openedInvoice.equals(call.getArgument(0))
                ?Optional.of(new GatewayOrder(openedInvoice,"AUTHENTICATION_NOT_NEEDED",amount,"VND",List.of())):Optional.empty());
        assertTrue(reserved()>0);

        assertEquals(2,gateway.runBatch().get("expired"));

        for(long id:List.of(none,opened))assertEquals("CANCELLED",orderStatus(id));
        assertEquals("EXPIRED",paymentStatus(unopened));assertEquals("EXPIRED",paymentStatus(abandoned));
        assertEquals(0,reserved());
        assertEquals(2,count("SELECT COUNT(*) FROM audit_logs WHERE action='ORDER_EXPIRED'"));
        assertEquals(0,count("SELECT COUNT(*) FROM refunds"));
        assertEquals(0,gateway.runBatch().get("expired"));
        assertEquals(2,count("SELECT COUNT(*) FROM order_status_history WHERE to_status='CANCELLED'"));
    }

    @Test void jobKeepsTheOrderWithoutAClearNegativeAnswerFromSePay()throws Exception{
        long order=order(customer,"ONLINE"),p=payment(order);BigDecimal amount=amount(p);String invoice=invoice(order,p);
        when(client.order(anyString())).thenReturn(Optional.empty());
        db.update("UPDATE payments SET sepay_next_check_at=NULL WHERE id=?",p);
        assertEquals(0,gateway.runBatch().get("expired"),"deadline not reached");

        overdue(p);
        when(client.order(anyString())).thenThrow(CommerceException.conflict("ONLINE_API_UNAVAILABLE","down"));
        assertEquals(0,gateway.runBatch().get("expired"),"API error");

        overdue(p);reset(client);
        when(client.order(anyString())).thenReturn(Optional.of(captured(invoice,amount.subtract(BigDecimal.ONE),"CARD")));
        assertEquals(0,gateway.runBatch().get("expired"),"mismatching capture");

        overdue(p);
        when(client.order(anyString())).thenReturn(Optional.of(new GatewayOrder(invoice,"PENDING",amount,"VND",captured(invoice,amount,"CARD").transactions())));
        assertEquals(0,gateway.runBatch().get("expired"),"approved transaction still settling");

        assertEquals("PENDING_CONFIRMATION",orderStatus(order));assertEquals("PENDING",paymentStatus(p));

        overdue(p);
        when(client.order(anyString())).thenReturn(Optional.of(captured(invoice,amount,"CARD")));
        var stats=gateway.runBatch();
        assertEquals(1,stats.get("confirmed"));assertEquals(0,stats.get("expired"));
        assertEquals("PENDING_CONFIRMATION",orderStatus(order));assertEquals("SUCCEEDED",paymentStatus(p));
    }

    @Test void confirmingAnUnpaidOnlineOrderKeepsItPayableAndNeverExpiresIt()throws Exception{
        long order=order(customer,"ONLINE"),p=payment(order);
        mvc.perform(post("/api/admin/orders/"+order+"/transitions").with(user(admin)).with(csrf()).contentType("application/json")
                .content("{\"fromStatus\":\"PENDING_CONFIRMATION\",\"toStatus\":\"CONFIRMED\",\"note\":\"Giữ đơn cho khách\"}")).andExpect(status().isOk());
        assertEquals(1,count("SELECT COUNT(*) FROM payments WHERE id=? AND expires_at IS NULL",p));
        db.update("UPDATE payments SET sepay_next_check_at=NULL WHERE id=?",p);
        when(client.order(anyString())).thenReturn(Optional.empty());
        assertEquals(0,gateway.runBatch().get("expired"));
        assertEquals("CONFIRMED",orderStatus(order));assertEquals("PENDING",paymentStatus(p));
    }

    @Test void moneyArrivingAfterExpiryIsRecordedWithOnePendingRefund()throws Exception{
        long order=order(customer,"ONLINE"),p=payment(order);overdue(p);
        when(client.order(anyString())).thenReturn(Optional.empty());
        assertEquals(1,gateway.runBatch().get("expired"));
        assertEquals(409,form(order,p,customer,"CARD").getResponse().getStatus());
        when(client.order(anyString())).thenReturn(Optional.of(captured(invoice(order,p),amount(p),"BANK_TRANSFER")));
        db.update("UPDATE payments SET sepay_next_check_at=NULL WHERE id=?",p);
        assertEquals(1,gateway.runBatch().get("confirmed"));
        assertEquals("CANCELLED",orderStatus(order));assertEquals("SUCCEEDED",paymentStatus(p));
        assertEquals(1,count("SELECT COUNT(*) FROM refunds WHERE payment_id=? AND status='PENDING'",p));
    }
}
