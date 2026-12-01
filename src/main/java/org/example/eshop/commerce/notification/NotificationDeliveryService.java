package org.example.eshop.commerce.notification;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.*;

@Service
public class NotificationDeliveryService {
    private final NotificationOutboxRepository outbox;private final Clock clock;
    public NotificationDeliveryService(NotificationOutboxRepository outbox,Clock clock){this.outbox=outbox;this.clock=clock;}
    private LocalDateTime now(){return LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public boolean deliver(long id){
        var now=now();if(!outbox.lockDue(id,now))return false;
        outbox.deliverToInbox(id,now);
        outbox.markSent(id,now);return true;
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED)
    public void failed(long id){
        var rows=outbox.lockOpenAttempts(id);if(rows.isEmpty())return;
        int attempts=rows.get(0)+1;var now=now();outbox.recordFailure(id,attempts>=5?"DEAD":"RETRY",attempts,now.plusSeconds(Math.min(3600,30L*(1L<<Math.min(attempts,6)))),now);
    }
}
