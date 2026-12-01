package org.example.eshop.commerce.order;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.math.BigDecimal;
import java.time.*;

@Service
public class OrderExpiryService {
    private final OrderRepository orderRows;private final OrderCancellationService cancellation;private final Clock clock;
    public OrderExpiryService(OrderRepository orderRows,OrderCancellationService cancellation,Clock clock){this.orderRows=orderRows;this.cancellation=cancellation;this.clock=clock;}
    private LocalDateTime now(){return LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);}
    private boolean lockOwner(long id){var owner=orderRows.findOwner(id).map(OrderRepository.OwnerRow::userId).orElse(null);if(owner==null)return false;orderRows.lockUser(owner);orderRows.find(id,true);return true;}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public boolean expire(long id){
        if(!lockOwner(id))return false;var headers=orderRows.findExpiryHeader(id);var deadline=(java.sql.Timestamp)headers.get("confirmation_expires_at");var retry=(java.sql.Timestamp)headers.get("expiry_retry_after");var now=now();
        if(!"PENDING_CONFIRMATION".equals(headers.get("status"))||deadline==null||deadline.toLocalDateTime().isAfter(now)||retry!=null&&retry.toLocalDateTime().isAfter(now)||headers.get("confirmed_at")!=null||((BigDecimal)headers.get("grand_total")).signum()<=0||orderRows.isDispatched(id))return false;
        orderRows.findCouponId(id).ifPresent(orderRows::lockCoupon);
        var payments=orderRows.lockPaymentKinds(id);
        if(payments.isEmpty()||payments.stream().anyMatch(p->!"COD".equals(p.get("method"))||!"COD".equals(p.get("provider"))||"SUCCEEDED".equals(p.get("status"))))return false;
        if(orderRows.countActiveRefunds(id)>0)return false;
        cancellation.cancelExpiredLocked(id,"Đơn COD hết thời hạn xác nhận của cửa hàng.");return true;
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED)
    public void failed(long id){if(!lockOwner(id))return;var rows=orderRows.findExpiryAttempts(id);if(rows.isEmpty())return;int attempts=Math.min(rows.get(0)+1,1000000);orderRows.scheduleExpiryRetry(id,attempts,now().plusSeconds(Math.min(3600,30L*(1L<<Math.min(attempts,6)))));}
}
