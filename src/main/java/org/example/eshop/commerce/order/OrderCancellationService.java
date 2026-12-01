package org.example.eshop.commerce.order;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.port.InventoryPort;
import org.example.eshop.commerce.port.OrderAuditPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

@Service
public class OrderCancellationService {
    private final OrderRepository orderRows;private final CheckoutQuoteService quotes;private final OrderQueryService orders;private final InventoryPort inventory;private final Clock clock;private final OrderAuditPort audit;
    public OrderCancellationService(OrderRepository orderRows,CheckoutQuoteService quotes,OrderQueryService orders,InventoryPort inventory,Clock clock,OrderAuditPort audit){this.orderRows=orderRows;this.quotes=quotes;this.orders=orders;this.inventory=inventory;this.clock=clock;this.audit=audit;}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> cancel(long id,String reason){
        long user=quotes.actorId();
        if(reason==null||reason.isBlank()||reason.length()>1000)throw CommerceException.invalid(Map.of("reason","Nhập lý do hủy từ1 đến1000 ký tự."));
        // Match checkout's user -> order -> coupon order. The history actor FK
        // must not acquire a late user lock while another checkout holds it.
        orderRows.lockUser(user);
        orderRows.findOwned(id,user,true);
        cancelLocked(id,user,reason,false);
        return orders.detailFor(id,user);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void cancelLocked(long id,long actor,String reason,boolean staff){
        cancelCore(id,actor,reason,staff,false);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void cancelExpiredLocked(long id,String reason){cancelCore(id,null,reason,false,true);}
    private void cancelCore(long id,Long actor,String reason,boolean staff,boolean expired){
        if(reason==null||reason.isBlank()||reason.length()>1000)throw CommerceException.invalid(Map.of("reason","Nhập lý do hủy từ1 đến1000 ký tự."));
        var order=orderRows.find(id,true);String before=order.get("status").toString();
        if("CANCELLED".equals(before))return;
        if(!(Set.of("PENDING_CONFIRMATION","CONFIRMED").contains(before)||(staff&&"PROCESSING".equals(before)))||orderRows.isDispatched(id))throw CommerceException.conflict("ORDER_NOT_CANCELLABLE","Đơn đã xử lý hoặc xuất giao. Vui lòng liên hệ cửa hàng.");
        // All lifecycle writers must lock the order first, then coupon, payment rows and inventory.
        orderRows.findCouponId(id).ifPresent(orderRows::lockCoupon);
        var payments=orderRows.lockPayments(id);
        inventory.releaseOrder(id);
        var now=LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);
        for(var p:payments){
            long payment=((Number)p.get("id")).longValue();
            if("SUCCEEDED".equals(p.get("status"))){
                BigDecimal held=orderRows.heldRefundAmount(payment);
                BigDecimal remainder=new BigDecimal(p.get("amount").toString()).subtract(held);
                if(remainder.signum()>0)orderRows.insertCancellationRefund(id,payment,p.get("provider"),remainder,p.get("currency"),"Hủy đơn: "+reason.trim().substring(0,Math.min(reason.trim().length(),990)),now);
            }
        }
        orderRows.closePendingPayments(id,expired?"EXPIRED":"CANCELLED",now);
        orderRows.cancelOpenShipments(id);
        orderRows.releaseCouponRedemptions(id);
        orderRows.markCancelled(id,reason.trim(),now);
        orderRows.insertHistory(id,before,"CANCELLED",actor,reason.trim(),now);
        if(expired)audit.appendSystem(id,"ORDER_EXPIRED",Map.of("status",before),Map.of("status","CANCELLED"));else audit.append(actor,id,"ORDER_STATUS_CHANGED",Map.of("status",before),Map.of("status","CANCELLED"));
    }
}
