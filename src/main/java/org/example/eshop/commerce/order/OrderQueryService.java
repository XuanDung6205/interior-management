package org.example.eshop.commerce.order;

import org.example.eshop.commerce.common.CommerceException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
@Transactional(readOnly=true)
public class OrderQueryService {
    private final OrderRepository orderRows;
    private final CheckoutQuoteService quote;
    private static final Set<String> STATUSES=Set.of("PENDING_CONFIRMATION","CONFIRMED","PROCESSING","COMPLETED","CANCELLED");
    public OrderQueryService(OrderRepository orderRows,CheckoutQuoteService quote){this.orderRows=orderRows;this.quote=quote;}
    public Map<String,Object> list(int page,int size,String status){
        long user=quote.actorId();
        if(page<0||size<1||size>100)throw CommerceException.badRequest("INVALID_PAGE","Trang phải >=0 và kích thước từ1 đến100.");
        status=status==null?"":status;
        if(!status.isEmpty()&&!STATUSES.contains(status))throw CommerceException.badRequest("INVALID_STATUS","Trạng thái đơn không hợp lệ.");
        long total=orderRows.countCustomerOrders(user,status);
        var items=orderRows.findCustomerOrders(user,status,size,(long)page*size);
        return Map.of("items",items,"page",page,"size",size,"totalElements",total,"totalPages",(total+size-1)/size);
    }
    public Map<String,Object> detail(long id){return detailFor(id,quote.actorId());}
    public Map<String,Object> detailFor(long id,long user){
        return snapshots(id,orderRows.findOwned(id,user,false));
    }
    Map<String,Object> detailForAdmin(long id){return snapshots(id,orderRows.find(id,false));}
    private Map<String,Object> snapshots(long id,Map<String,Object> order){
        order.put("items",orderRows.findItems(id));
        order.put("shippingAddress",orderRows.findShippingAddress(id).orElse(null));
        order.put("payments",orderRows.findPayments(id));
        order.put("shipments",orderRows.findShipments(id));
        order.put("shipmentEvents",orderRows.findShipmentEvents(id));
        order.put("history",orderRows.findHistory(id));
        order.put("refunds",orderRows.findRefunds(id));
        boolean canCancel=Set.of("PENDING_CONFIRMATION","CONFIRMED").contains(order.get("status"))&&!orderRows.isDispatched(id);
        order.put("canCancel",canCancel);
        order.put("cancellationMessage",canCancel?"Bạn có thể hủy trước khi đơn được xử lý/xuất giao. Khoản đã thu sẽ được đưa vào yêu cầu hoàn tiền.":"CANCELLED".equals(order.get("status"))?"Đơn đã được hủy.":"Đơn đã được xử lý hoặc xuất giao. Vui lòng liên hệ cửa hàng để được hỗ trợ.");
        return order;
    }
}
