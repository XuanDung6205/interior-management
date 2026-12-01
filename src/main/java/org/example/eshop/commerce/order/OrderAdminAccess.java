package org.example.eshop.commerce.order;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.port.*;
import org.springframework.stereotype.Component;
import java.util.*;

@Component
public class OrderAdminAccess {
    private final CurrentActorPort actors;
    private final OrderRepository orderRows;
    public OrderAdminAccess(CurrentActorPort actors,OrderRepository orderRows){this.actors=actors;this.orderRows=orderRows;}
    public long requireStaff(){
        var actor=actors.currentActor();
        if(actor.userId()==null||Collections.disjoint(actor.roles(),Set.of("ADMIN","STAFF")))throw CommerceException.forbidden("Bạn cần quyền nhân viên hoặc quản trị viên.");
        return actor.userId();
    }
    /** The owner is immutable; lock referenced users first so later history FKs cannot invert locks. */
    public Map<String,Object> lock(long id,long actor){
        Long owner=orderRows.findOwner(id).orElseThrow(()->CommerceException.notFound("Không tìm thấy đơn hàng.")).userId();var ids=new TreeSet<Long>();ids.add(actor);if(owner!=null)ids.add(owner);
        for(long user:ids)orderRows.lockUser(user);
        var order=orderRows.find(id,true);
        Long current=orderRows.currentOwnerId(id);
        if(!Objects.equals(owner,current))throw CommerceException.conflict("ORDER_OWNER_CHANGED","Chủ đơn đã thay đổi. Vui lòng tải lại.");
        return order;
    }
}
