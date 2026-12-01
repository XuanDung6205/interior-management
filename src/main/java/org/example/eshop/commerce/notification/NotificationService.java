package org.example.eshop.commerce.notification;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.order.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;

@Service
@Transactional(readOnly=true)
public class NotificationService {
    private final NotificationRepository notifications;private final CheckoutQuoteService actors;private final Clock clock;
    public NotificationService(NotificationRepository notifications,CheckoutQuoteService actors,Clock clock){this.notifications=notifications;this.actors=actors;this.clock=clock;}
    public Map<String,Object> list(int page,int size,boolean unread){
        long actor=actors.actorId();if(page<0||size<1||size>100)throw CommerceException.badRequest("INVALID_PAGE","Phân trang không hợp lệ.");long count=notifications.count(actor,unread);
        var rows=notifications.find(actor,unread,size,(long)page*size);for(var row:rows)row.put("href","/orders/"+row.get("orderId"));
        return Map.of("items",rows,"page",page,"size",size,"totalElements",count,"totalPages",(count+size-1)/size,"unreadCount",unreadCount());
    }
    public long unreadCount(){return notifications.countUnread(actors.actorId());}
    @Transactional
    public Map<String,Object> read(long id){long actor=actors.actorId();notifications.markRead(id,actor,LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC));var rows=notifications.findReadState(id,actor);if(rows.isEmpty())throw CommerceException.notFound("Không tìm thấy thông báo của bạn.");return rows.get(0);}
}
