package org.example.eshop.commerce.order;

import org.example.eshop.commerce.common.CommerceException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
@Transactional(readOnly=true)
public class AdminOrderQueryService {
    private final OrderRepository orderRows;private final OrderQueryService snapshots;private final OrderAdminAccess access;private final OrderLifecyclePolicy policy;
    public AdminOrderQueryService(OrderRepository orderRows,OrderQueryService snapshots,OrderAdminAccess access,OrderLifecyclePolicy policy){this.orderRows=orderRows;this.snapshots=snapshots;this.access=access;this.policy=policy;}
    public Map<String,Object> list(int page,int size,String status,String query){
        return list(page,size,status,query,"","");
    }
    public Map<String,Object> list(int page,int size,String status,String query,String fromDate,String toDate){
        access.requireStaff();
        if(page<0||size<1||size>100)throw CommerceException.badRequest("INVALID_PAGE","Trang phải >=0 và kích thước từ1 đến100.");
        var filter=AdminOrderSearch.parse(status,query,fromDate,toDate);
        long total=orderRows.countAdminOrders(filter);
        var items=orderRows.findAdminOrders(filter,size,(long)page*size);
        items.forEach(this::nestCustomer);
        return Map.of("items",items,"page",page,"size",size,"totalElements",total,"totalPages",(total+size-1)/size);
    }
    public Map<String,Object> detail(long id){
        access.requireStaff();var order=snapshots.detailForAdmin(id);
        var meta=orderRows.findAdminMeta(id);
        nestCustomer(meta);order.putAll(meta);
        var options=policy.options(id,order.get("status").toString());order.put("allowedTransitions",options.allowedTransitions());order.put("blockedTransitions",options.blockedTransitions());
        return order;
    }
    private void nestCustomer(Map<String,Object> row){
        var customer=new LinkedHashMap<String,Object>();
        for(var pair:Map.of("id","customerId","username","customerUsername","fullName","customerFullName","email","customerEmail").entrySet())customer.put(pair.getKey(),row.remove(pair.getValue()));
        row.put("customer",customer);
    }
}
