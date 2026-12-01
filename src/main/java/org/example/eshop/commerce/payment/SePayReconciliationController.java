package org.example.eshop.commerce.payment;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.order.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
public class SePayReconciliationController {
    private final OrderAdminAccess access;
    private final SePaySettings settings;
    private final SePayApiClient client;
    private final SePayEventService events;
    private final PaymentQueryService queries;
    private final SePayAutomationService automation;private final SePayEventReviewService review;
    public SePayReconciliationController(OrderAdminAccess access,SePaySettings settings,SePayApiClient client,SePayEventService events,PaymentQueryService queries,SePayAutomationService automation,SePayEventReviewService review){this.access=access;this.settings=settings;this.client=client;this.events=events;this.queries=queries;this.automation=automation;this.review=review;}
    public record Request(String transactionId){}
    @GetMapping("/api/payments/sepay/config") public Object config(){return settings.publicView();}
    @PostMapping("/api/admin/payments/{id}/sepay/reconcile")
    public Object reconcile(@PathVariable long id,@RequestBody Request request){
        access.requireStaff();settings.requireEnabled();
        var summary=queries.staff(id);
        var selected=((List<?>)summary.get("items")).stream().map(v->(Map<?,?>)v).filter(p->((Number)p.get("id")).longValue()==id).findFirst().orElseThrow();
        if(!SePaySettings.PROVIDER.equals(selected.get("provider")))throw CommerceException.conflict("SEPAY_PAYMENT_REQUIRED","Khoản thanh toán không thuộc SePay Sandbox.");
        // HTTP completes before the processor opens its database transaction.
        var result=events.process(client.transaction(request.transactionId()),id);
        var updated=new LinkedHashMap<>(queries.staff(id));updated.put("reconciliation",result);return updated;
    }
    @GetMapping("/api/admin/payments/sepay/events")
    public Object recent(@RequestParam(defaultValue="FAILED")String status,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="ALL")String reviewStatus){
        return review.recent(status,page,reviewStatus);
    }
    public record ReviewRequest(String note,String expectedReviewStatus){}
    @PostMapping("/api/admin/payments/sepay/events/{id}/review")public Object review(@PathVariable long id,@RequestBody ReviewRequest request){return review.review(id,request.note(),request.expectedReviewStatus());}
    @GetMapping("/api/admin/payments/sepay/jobs")public Object jobs(){access.requireStaff();return automation.jobs();}
    @PostMapping("/api/admin/payments/sepay/jobs/run")public Object run(){access.requireStaff();settings.requireEnabled();return automation.runBatch();}
    @PostMapping("/api/admin/payments/{id}/sepay/reconcile-code")public Object code(@PathVariable long id){access.requireStaff();queries.staff(id);var result=automation.reconcile(id);var response=new LinkedHashMap<>(queries.staff(id));response.put("reconciliationSummary",result);return response;}
}
