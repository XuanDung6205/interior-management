package org.example.eshop.commerce.order;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.port.InventoryPort;
import org.example.eshop.commerce.tracking.CommerceTrackingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.context.ApplicationEventPublisher;

@Service
public class CheckoutService {
    private final OrderRepository orderRows;
    private final CheckoutQuoteService quotes;
    private final OrderQueryService orders;
    private final InventoryPort inventory;
    private final Clock clock;
    private final long confirmationTtl;
    private final org.example.eshop.commerce.payment.SePayPayments sepay;
    private final ApplicationEventPublisher events;
    private org.example.eshop.commerce.payment.SePayGatewayPayments card;
    @org.springframework.beans.factory.annotation.Autowired void cardPayments(org.example.eshop.commerce.payment.SePayGatewayPayments payments){card=payments;}
    @Autowired(required = false) private CommerceTrackingService tracking;
    public CheckoutService(OrderRepository orderRows,CheckoutQuoteService quotes,OrderQueryService orders,InventoryPort inventory,Clock clock,org.example.eshop.commerce.payment.SePayPayments sepay,ApplicationEventPublisher events,@Value("${commerce.order.confirmation-ttl-seconds:86400}")long confirmationTtl){this.sepay=sepay;this.events=events;this.orderRows=orderRows;this.quotes=quotes;this.orders=orders;this.inventory=inventory;this.clock=clock;if(confirmationTtl<60||confirmationTtl>604800)throw new IllegalArgumentException("COD confirmation TTL must be60..604800seconds");this.confirmationTtl=confirmationTtl;}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> place(CheckoutRequest request,String key){
        long user=quotes.actorId();quotes.validate(request);
        if(key==null||!key.matches("[A-Za-z0-9_-]{8,64}"))throw CommerceException.badRequest("INVALID_IDEMPOTENCY_KEY","Idempotency-Key phải có8–64 chữ, số, _ hoặc -.");
        if(request.quoteFingerprint()==null||!request.quoteFingerprint().matches("[a-f0-9]{64}"))throw CommerceException.badRequest("QUOTE_REQUIRED","Vui lòng xem trước đơn hàng trước khi đặt.");
        // Per-user lock serializes duplicate submissions even before an order row exists.
        orderRows.lockUser(user);
        String scopedKey=quotes.hash(List.of(user,key));String requestHash=quotes.hash(request);
        var existing=orderRows.findByIdempotencyKey(user,scopedKey);
        if(existing.isPresent()){
            if(!existing.get().requestFingerprint().equals(requestHash))throw CommerceException.conflict("IDEMPOTENCY_CONFLICT","Khóa đã dùng cho nội dung khác. Vui lòng tạo yêu cầu mới.");
            return orders.detailFor(existing.get().id(),user);
        }
        if(!orderRows.lockActiveCart(request.cartId(),user))throw CommerceException.conflict("CART_UNAVAILABLE","Giỏ đã đặt hoặc không thuộc tài khoản hiện tại.");
        var calculation=quotes.calculate(request,user,true);var q=calculation.quote();
        if(!q.quoteFingerprint().equals(request.quoteFingerprint()))throw new QuoteChangedException(q);
        var now=LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);
        String number="NN-"+UUID.randomUUID().toString().replace("-","").toUpperCase(Locale.ROOT);
        long id=orderRows.insertOrder(number,user,scopedKey,requestHash,q,calculation.couponId(),request.customerNote(),now);
        var holds=new ArrayList<InventoryPort.ReservationLine>();
        for(var line:q.items()){
            long itemId=orderRows.insertItem(id,line);
            holds.add(new InventoryPort.ReservationLine(itemId,line.variantId(),line.quantity()));
        }
        inventory.reserve(holds);
        orderRows.insertShippingAddress(id,q.shippingAddress());
        orderRows.insertPlacedHistory(id,user,now);
        if(calculation.couponId()!=null)orderRows.insertCouponReservation(calculation.couponId(),id,user,q.discountAmount(),now);
        if(new BigDecimal(q.grandTotal()).signum()>0&&"SEPAY".equals(q.paymentMethod()))sepay.insert(id,new BigDecimal(q.grandTotal()),"checkout:"+id,now);
        else if(new BigDecimal(q.grandTotal()).signum()>0&&"ONLINE".equals(q.paymentMethod()))card.insert(id,new BigDecimal(q.grandTotal()),"checkout:"+id,now);
        else if(new BigDecimal(q.grandTotal()).signum()>0)orderRows.insertPendingPayment(id,q.paymentMethod(),"COD".equals(q.paymentMethod())?"COD":"MANUAL_BANK","checkout:"+id,q.grandTotal(),now);
        if("COD".equals(q.paymentMethod())&&new BigDecimal(q.grandTotal()).signum()>0)orderRows.setConfirmationDeadline(id,now.plusSeconds(confirmationTtl));
        orderRows.queuePlacedNotification(clock,id);
        int converted=orderRows.convertCart(request.cartId(),user,now);
        if(converted!=1)throw CommerceException.conflict("CART_UNAVAILABLE","Giỏ hàng đã thay đổi.");
        // Ghi sự kiện ORDER_PLACED xác nhận từ server sau khi đơn đã tạo xong (fail-safe ko ảnh hưởng transaction đặt đơn)
        if (tracking != null) {
            tracking.recordServerEvent("ORDER_PLACED", "order-" + id, user, null, null, id, null);
        }
        var detail = orders.detailFor(id,user);
        orderRows.findOrderEmailRecipient(user).filter(recipient -> recipient.email() != null && !recipient.email().isBlank())
                .ifPresent(recipient -> events.publishEvent(new OrderPlacedEmailEvent(recipient.email(), recipient.fullName(), detail)));
        return detail;
    }
}
