package org.example.eshop.commerce.order;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.Map;
@Service
public class OrderExpiryJob {
    private final OrderRepository orderRows;private final OrderExpiryService expiry;private final Clock clock;
    public OrderExpiryJob(OrderRepository orderRows,OrderExpiryService expiry,Clock clock){this.orderRows=orderRows;this.expiry=expiry;this.clock=clock;}
    public Map<String,Integer> runBatch(){var now=LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);var ids=orderRows.findExpiredCodOrderIds(now);int expired=0,skipped=0,failed=0;for(long id:ids){try{if(expiry.expire(id))expired++;else skipped++;}catch(RuntimeException error){failed++;try{expiry.failed(id);}catch(RuntimeException unavailable){/* Due row and business hold survive until DB recovery. */}}}return Map.of("scanned",ids.size(),"expired",expired,"skipped",skipped,"failed",failed);}
}
