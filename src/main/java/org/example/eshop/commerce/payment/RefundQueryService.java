package org.example.eshop.commerce.payment;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.order.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.*;

@Service
@Transactional(readOnly=true)
public class RefundQueryService {
    private final PaymentRepository rows;private final OrderAdminAccess access;private final RefundPolicy policy;private final SePayRefundSettings sepay;
    public RefundQueryService(PaymentRepository rows,OrderAdminAccess access,RefundPolicy policy,SePayRefundSettings sepay){this.rows=rows;this.access=access;this.policy=policy;this.sepay=sepay;}
    long orderId(long refund){return rows.findOrderIdOfRefund(refund).orElseThrow(()->CommerceException.notFound("Không tìm thấy yêu cầu hoàn tiền."));}
    List<Map<String,Object>> payments(long id,boolean lock){return rows.findRefundablePayments(id,lock);}
    List<Map<String,Object>> refunds(long id,boolean lock){return rows.findRefunds(id,lock);}
    public Map<String,Object> order(long id){access.requireStaff();return summary(rows.findOrder(id),null);}
    public Map<String,Object> detail(long id){access.requireStaff();return summary(rows.findOrder(orderId(id)),id);}
    Map<String,Object> summary(Map<String,Object> order,Long selected){
        long id=((Number)order.get("id")).longValue();var payments=payments(id,false);var refunds=refunds(id,false);var returns=policy.eligibleReturns(order,refunds);
        BigDecimal collected=payments.stream().filter(p->"SUCCEEDED".equals(p.get("status"))).map(p->RefundPolicy.money(p.get("amount"))).reduce(BigDecimal.ZERO,BigDecimal::add);
        BigDecimal pending=refunds.stream().filter(r->"PENDING".equals(r.get("status"))).map(r->RefundPolicy.money(r.get("amount"))).reduce(BigDecimal.ZERO,BigDecimal::add);
        BigDecimal refunded=refunds.stream().filter(r->"SUCCEEDED".equals(r.get("status"))).map(r->RefundPolicy.money(r.get("amount"))).reduce(BigDecimal.ZERO,BigDecimal::add);
        var budgets=new ArrayList<Map<String,Object>>();var byPayment=new HashMap<Long,Map<String,Object>>();boolean availableManual=false;
        for(var p:payments){
            long payment=((Number)p.get("id")).longValue();byPayment.put(payment,p);var budget=new LinkedHashMap<>(p);budget.remove("sepayTransactionId");budget.remove("sepayBankAccountId");
            BigDecimal held=policy.held(refunds,payment,null),done=refunds.stream().filter(r->"SUCCEEDED".equals(r.get("status"))&&((Number)r.get("paymentId")).longValue()==payment).map(r->RefundPolicy.money(r.get("amount"))).reduce(BigDecimal.ZERO,BigDecimal::add);
            BigDecimal available=RefundPolicy.manual(p)?RefundPolicy.money(p.get("amount")).subtract(held).max(BigDecimal.ZERO):BigDecimal.ZERO;
            budget.put("pendingRefundAmount",RefundPolicy.amount(held.subtract(done)));budget.put("refundedAmount",RefundPolicy.amount(done));budget.put("availableRefundAmount",RefundPolicy.amount(available));budget.put("canRefund",RefundPolicy.manual(p)&&available.signum()>0);availableManual|=Boolean.TRUE.equals(budget.get("canRefund"));budgets.add(budget);
        }
        String block=!availableManual?"REFUND_EXCEEDS_BALANCE":!"CANCELLED".equals(order.get("status"))&&returns.stream().noneMatch(r->RefundPolicy.money(r.get("availableRefundAmount")).signum()>0)?"RETURN_NOT_REFUNDABLE":null;
        var result=new LinkedHashMap<String,Object>();result.put("orderId",id);result.put("orderNumber",order.get("orderNumber"));result.put("orderStatus",order.get("status"));result.put("currency",order.get("currency"));result.put("collectedAmount",RefundPolicy.amount(collected));result.put("pendingRefundAmount",RefundPolicy.amount(pending));result.put("refundedAmount",RefundPolicy.amount(refunded));result.put("availableRefundAmount",RefundPolicy.amount(collected.subtract(pending).subtract(refunded).max(BigDecimal.ZERO)));result.put("canCreate",block==null);result.put("createBlockReason",block);result.put("payments",budgets);result.put("returns",returns);result.put("items",refunds.stream().map(r->view(r,byPayment.get(((Number)r.get("paymentId")).longValue()))).toList());if(selected!=null)result.put("selectedRefundId",selected);return result;
    }
    private Map<String,Object> view(Map<String,Object> r,Map<String,Object> payment){
        var result=new LinkedHashMap<>(r);result.remove("processorId");result.remove("processorName");var processor=new LinkedHashMap<String,Object>();processor.put("id",r.get("processorId"));processor.put("fullName",r.get("processorName"));result.put("processedBy",r.get("processorId")==null?null:processor);
        for(String field:List.of("sepayExecutionState","sepayRequestKey","sepayRefundId"))result.remove(field);if(SePaySettings.PROVIDER.equals(r.get("provider")))result.put("sepayExecution",sepay.view(r,payment));
        boolean allowed=!SePayRefundSettings.claimed(r)&&"PENDING".equals(r.get("status"))&&payment!=null&&RefundPolicy.manual(payment)&&Objects.equals(r.get("provider"),payment.get("provider"));result.put("canConfirm",allowed);result.put("canCancel",allowed);result.put("actionBlockReason",allowed?null:SePayRefundSettings.claimed(r)?"SEPAY_REFUND_EXECUTION_CLAIMED":"REFUND_NOT_PENDING");return result;
    }
    public Map<String,Object> list(int page,int size,String status,String query){
        access.requireStaff();status=status.trim();query=query.trim();if(page<0||size<1||size>100||query.length()>150||!status.isEmpty()&&!Set.of("PENDING","SUCCEEDED","FAILED","CANCELLED").contains(status))throw CommerceException.badRequest("INVALID_FILTER","Bộ lọc hoặc phân trang không hợp lệ.");
        long count=rows.countStaffRefunds(status,query);
        var found=rows.findStaffRefunds(status,query,size,(long)page*size);
        var items=new ArrayList<Map<String,Object>>();for(var row:found){var p=new LinkedHashMap<String,Object>();p.put("method",row.get("paymentMethod"));p.put("provider",row.get("paymentProvider"));p.put("status",row.get("paymentStatus"));p.put("sepayTransactionId",row.get("sepayTransactionId"));p.put("sepayBankAccountId",row.get("sepayBankAccountId"));var r=new LinkedHashMap<>(row);for(String field:List.of("paymentMethod","paymentProvider","paymentStatus","orderNumber","orderStatus","customerId","username","fullName","sepayTransactionId","sepayBankAccountId"))r.remove(field);var item=view(r,p);item.put("orderNumber",row.get("orderNumber"));item.put("orderStatus",row.get("orderStatus"));var customer=new LinkedHashMap<String,Object>();customer.put("id",row.get("customerId"));customer.put("username",row.get("username"));customer.put("fullName",row.get("fullName"));item.put("customer",customer);items.add(item);}
        return Map.of("items",items,"page",page,"size",size,"totalElements",count,"totalPages",(count+size-1)/size);
    }
}
