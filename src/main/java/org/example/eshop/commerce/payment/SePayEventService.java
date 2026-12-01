package org.example.eshop.commerce.payment;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.port.OrderAuditPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;

@Service
public class SePayEventService {
    private final SePayRepository sepay;
    private final PaymentRepository payments;
    private final OrderAuditPort audit;
    private final ObjectMapper mapper;
    private final Clock clock;
    public SePayEventService(SePayRepository sepay,PaymentRepository payments,OrderAuditPort audit,ObjectMapper mapper,Clock clock){this.sepay=sepay;this.payments=payments;this.audit=audit;this.mapper=mapper;this.clock=clock;}

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> process(SePayTransfer t,Long expectedPayment){
        String payload=mapper.writeValueAsString(t.facts());
        var candidates=sepay.findPaymentsByCode(t.code());
        Long payment=candidates.isEmpty()?null:((Number)candidates.get(0).get("id")).longValue();
        if(expectedPayment!=null&&!Objects.equals(expectedPayment,payment))throw CommerceException.conflict("SEPAY_TRANSACTION_MISMATCH","Giao dịch không khớp khoản thanh toán đang đối soát.");
        // Claim the provider event before monetary locks; retries serialize on this unique key.
        sepay.claimEvent(t.eventId(),payload);
        var event=sepay.lockEvent(t.eventId());
        long eventId=((Number)event.get("id")).longValue();
        if(!mapper.readTree(event.get("payload").toString()).equals(mapper.readTree(payload)))throw CommerceException.conflict("SEPAY_EVENT_CONFLICT","Mã giao dịch SePay đã tồn tại với dữ liệu khác.");
        boolean replay=!"RECEIVED".equals(event.get("processing_status"));
        if(replay&&!("PROCESSED".equals(event.get("processing_status"))&&t.providerTransactionId()!=null&&t.bankAccountId()!=null))return result(eventId,event.get("processing_status").toString(),true);
        if(payment==null)return finish(eventId,"IGNORED","UNKNOWN_PAYMENT_CODE");
        long orderId=((Number)candidates.get(0).get("orderId")).longValue();
        payments.findOrderOwner(orderId).ifPresent(payments::lockUser);
        var order=payments.lockOrder(orderId);
        var coupon=payments.findCouponId(orderId);
        coupon.ifPresent(payments::lockCoupon);
        var p=sepay.lockPaymentRow(payment);
        sepay.linkEventToPayment(eventId,payment);
        boolean match="in".equals(t.direction()) && t.validCode() && t.containsSnapshot((String)p.get("sepay_content")) && t.subAccount().isEmpty()
                && t.bank().equalsIgnoreCase(Objects.toString(p.get("sepay_bank"),""))
                && t.account().equals(p.get("sepay_account_number"))
                && "VND".equals(p.get("currency")) && t.amount().compareTo((BigDecimal)p.get("amount"))==0;
        // The same canonical API event may later include optional provider UUIDs.
        // Enrich only the verified original collection; preserve its event and money state.
        if(replay){if(match&&"SUCCEEDED".equals(p.get("status"))&&!t.reference().isBlank()&&collectionReference(t).equals(p.get("provider_transaction_id")))metadata(payment,t);return result(eventId,event.get("processing_status").toString(),true);}
        if(!match)return finish(eventId,"FAILED","TRANSFER_MISMATCH");
        if(t.reference().isBlank())return finish(eventId,"FAILED","MISSING_BANK_REFERENCE");
        String reference=collectionReference(t);
        if("SUCCEEDED".equals(p.get("status"))){
            var prior=sepay.findProcessedEvents(payment);
            String source=t.eventId().substring(0,t.eventId().indexOf(':')+1);
            boolean sameSource=prior.stream().anyMatch(e->e.get("eventId").toString().startsWith(source));
            boolean equivalent=prior.stream().anyMatch(e->mapper.readTree(e.get("payload").toString()).equals(mapper.readTree(payload)));
            boolean duplicate=!sameSource&&reference.equals(p.get("provider_transaction_id"))&&equivalent;
            if(duplicate)metadata(payment,t);
            return finish(eventId,duplicate?"PROCESSED":"FAILED",duplicate?null:"ADDITIONAL_TRANSFER_REQUIRES_REVIEW");
        }
        boolean late="CANCELLED".equals(order.get("status"));
        if(!(late?Set.of("PENDING","CANCELLED","EXPIRED"):Set.of("PENDING")).contains(p.get("status")))return finish(eventId,"FAILED","PAYMENT_STATE_REQUIRES_REVIEW");
        BigDecimal collected=payments.sumCollected(orderId);
        if(t.amount().compareTo(new BigDecimal(order.get("grandTotal").toString()).subtract(collected))>0)return finish(eventId,"FAILED","PAYMENT_EXCEEDS_BALANCE");
        int existing=sepay.countPaymentsWithReference(SePaySettings.PROVIDER,reference);
        if(existing>0)return finish(eventId,"FAILED","REFERENCE_ALREADY_USED");
        LocalDateTime now=LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);
        sepay.markPaymentSucceeded(payment,reference,now);
        metadata(payment,t);
        payments.clearOrderConfirmationDeadline(orderId);
        if(late)sepay.insertLateCollectionRefund(orderId,payment,SePaySettings.PROVIDER,t.amount(),"SePay Sandbox: khoản thu đến sau khi hủy đơn; chờ hoàn thủ công.",now);
        else if(coupon.isPresent()&&collected.add(t.amount()).compareTo(new BigDecimal(order.get("grandTotal").toString()))>=0){
            int changed=payments.applyCouponRedemption(orderId,now);
            if(changed!=1)throw CommerceException.conflict("COUPON_RESERVATION_CHANGED","Cần kiểm tra lượt ưu đãi của đơn.");
        }
        audit.appendSystem(orderId,"SEPAY_PAYMENT_CONFIRMED",Map.of("paymentId",payment,"status",p.get("status")),Map.of("paymentId",payment,"status","SUCCEEDED","amount",t.amount().toPlainString(),"lateCollection",late));
        return finish(eventId,"PROCESSED",null);
    }
    static String collectionReference(SePayTransfer t){try{return "SEPAY-"+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((t.bank().toUpperCase(Locale.ROOT)+"|"+t.account()+"|"+t.reference()).getBytes(StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private void metadata(long payment,SePayTransfer t){if(t.providerTransactionId()!=null&&t.bankAccountId()!=null)sepay.saveTransferIds(payment,t.providerTransactionId(),t.bankAccountId());}
    private Map<String,Object> finish(long id,String status,String reason){sepay.finishEvent(id,status,reason,LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC));return result(id,status,false);}
    private static Map<String,Object> result(long id,String status,boolean duplicate){return Map.of("success",true,"eventId",id,"processingStatus",status,"duplicate",duplicate);}
}
