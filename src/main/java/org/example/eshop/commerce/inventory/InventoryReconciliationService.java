package org.example.eshop.commerce.inventory;

import org.example.eshop.commerce.order.OrderAdminAccess;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class InventoryReconciliationService {
    private final InventoryReconciliationRepository repository;
    private final OrderAdminAccess access;
    private final Clock clock;

    public InventoryReconciliationService(InventoryReconciliationRepository repository,OrderAdminAccess access,Clock clock) {
        this.repository=repository;this.access=access;this.clock=clock;
    }

    /** actor is null when the scheduled job runs it; a staff member must be signed in otherwise. */
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> run(Long actor) {
        if(actor!=null)access.requireStaff();
        var now=LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);
        repository.captureMissingBaselines(now);
        var balances=repository.balancesWithExpectedValues();
        var discrepancies=balances.stream().filter(row -> number(row,"onHand")!=number(row,"expectedOnHand")
                || number(row,"reserved")!=number(row,"expectedReserved")).toList();
        long id=repository.insertRun(now,balances.size(),discrepancies.size(),actor);
        for(var row:discrepancies)repository.insertLine(id,number(row,"warehouseId"),number(row,"variantId"),number(row,"onHand"),
                number(row,"expectedOnHand"),number(row,"reserved"),number(row,"expectedReserved"));
        return report(id);
    }

    @Transactional(readOnly=true)
    public Map<String,Object> latest() {
        access.requireStaff();
        return repository.findLatestRunId().map(this::report).orElse(Map.of("run",Map.of(),"lines",List.of()));
    }

    private Map<String,Object> report(long id) {
        var result=new LinkedHashMap<String,Object>();
        result.put("run",repository.findRun(id));
        result.put("lines",repository.findLines(id));
        return result;
    }

    private static long number(Map<String,Object> row,String key) {
        Object value=row.get(key);
        return value instanceof Number n?n.longValue():new java.math.BigDecimal(value.toString()).longValueExact();
    }
}
