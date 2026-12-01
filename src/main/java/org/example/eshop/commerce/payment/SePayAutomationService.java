package org.example.eshop.commerce.payment;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.order.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.*;
import java.util.*;

/** Claims and financial mutations are short transactions; provider IO happens between them. */
@Service
public class SePayAutomationService {
    private final SePayRepository sepay;private final PaymentRepository payments;private final SePayApiClient client;private final SePayEventService events;
    private final SePaySettings settings;private final SePayAutomationSettings config;
    private final OrderCancellationService cancellation;private final Clock clock;private final TransactionTemplate tx;
    public SePayAutomationService(SePayRepository sepay,PaymentRepository payments,SePayApiClient client,SePayEventService events,SePaySettings settings,SePayAutomationSettings config,OrderCancellationService cancellation,Clock clock,PlatformTransactionManager manager){
        this.sepay=sepay;this.payments=payments;this.client=client;this.events=events;this.settings=settings;this.config=config;this.cancellation=cancellation;this.clock=clock;tx=new TransactionTemplate(manager);tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }
    private LocalDateTime now(){return LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);}
    public Map<String,Object> jobs(){var result=new LinkedHashMap<>(config.view(settings));result.put("batchSize",config.batchSize);result.put("canRun",settings.canReconcile());result.put("queue",sepay.findQueueStats(now()));return result;}
    public Map<String,Object> runBatch(){
        var stats=new LinkedHashMap<String,Object>();for(String key:List.of("scanned","reconciled","expired","deferred","failed"))stats.put(key,0);
        if(!settings.canReconcile())return stats;
        var at=now();var rows=sepay.findDueTransferPayments(at,at.minusHours(config.lateHours),config.batchSize);
        for(var row:rows){increment(stats,"scanned");try{var result=reconcile(((Number)row.get("id")).longValue());if((Boolean)result.get("expired"))increment(stats,"expired");else if(((Number)result.get("matched")).intValue()>0)increment(stats,"reconciled");else increment(stats,"deferred");}catch(Exception e){increment(stats,"failed");}}
        return stats;
    }
    private static void increment(Map<String,Object> stats,String key){stats.put(key,((Number)stats.get(key)).intValue()+1);}
    public Map<String,Object> reconcile(long payment){
        settings.requireEnabled();String lease=UUID.randomUUID().toString();var at=now();
        var rows=sepay.findTransferCode(payment);
        if(rows.isEmpty())throw CommerceException.conflict("SEPAY_PAYMENT_REQUIRED","Khoản thanh toán không thuộc SePay Sandbox.");
        boolean claimed=Boolean.TRUE.equals(tx.execute(s->sepay.claimLease(payment,lease,at.plusMinutes(5),at)==1));
        if(!claimed)throw CommerceException.conflict("SEPAY_CHECK_BUSY","Khoản thanh toán đang được đối soát. Hãy thử lại sau.");
        try{
            var found=client.searchCode(Objects.toString(rows.get(0).get("code"),""));int matched=0;boolean safe=found.complete();
            for(var t:found.transfers()){
                if(!Objects.equals(t.code(),rows.get(0).get("code"))){safe=false;continue;}
                var outcome=events.process(t,payment);if("PROCESSED".equals(outcome.get("processingStatus")))matched++;else safe=false;
            }
            boolean expire=safe&&found.transfers().isEmpty()&&Boolean.TRUE.equals(tx.execute(s->expireLocked(payment,lease)));
            finish(payment,lease,safe?"VERIFIED":"INCOMPLETE",!safe);
            return Map.of("checked",found.transfers().size(),"matched",matched,"complete",safe,"expired",expire);
        }catch(RuntimeException e){finish(payment,lease,"API_OR_PROCESSING_ERROR",true);throw e;}
    }
    private boolean expireLocked(long payment,String lease){
        var ids=sepay.findOrderAndOwnerOfPayment(payment);if(ids.isEmpty()||ids.get(0).get("owner")==null)return false;
        long order=((Number)ids.get(0).get("orderId")).longValue();payments.lockUser(((Number)ids.get(0).get("owner")).longValue());var header=payments.lockOrder(order);
        if(!"PENDING_CONFIRMATION".equals(header.get("status"))||payments.isDispatched(order)||sepay.findConfirmedAt(order)!=null)return false;
        payments.findCouponId(order).ifPresent(payments::lockCoupon);
        var attempts=sepay.lockOrderPaymentLeases(order);var at=now();
        for(var p:attempts){if(!SePaySettings.PROVIDER.equals(p.get("provider"))||!"PENDING".equals(p.get("status"))||p.get("expiresAt")==null||Instant.parse(p.get("expiresAt").toString()).isAfter(clock.instant()))return false;}
        // Only this single active attempt has a current negative proof. Other attempts require staff review.
        if(attempts.size()!=1||!lease.equals(attempts.get(0).get("lease"))||attempts.get(0).get("leaseUntil")==null||!Instant.parse(attempts.get(0).get("leaseUntil").toString()).isAfter(clock.instant()))return false;
        if(sepay.countActiveRefunds(order)>0||sepay.countSettledEvents(payment)>0)return false;
        cancellation.cancelExpiredLocked(order,"Đơn SePay Sandbox hết thời hạn thanh toán; đã đối soát không có giao dịch.");return true;
    }
    private void finish(long payment,String lease,String result,boolean failed){tx.executeWithoutResult(s->{
        var rows=sepay.lockCheckAttempts(payment,lease);if(rows.isEmpty())return;int attempts=failed?Math.min(1000000,rows.get(0)+1):0;long delay=failed?Math.min(3600,config.intervalSeconds*(1L<<Math.min(attempts,6))):config.intervalSeconds;
        sepay.releaseLease(payment,lease,result,attempts,now(),now().plusSeconds(delay));
    });}
}
