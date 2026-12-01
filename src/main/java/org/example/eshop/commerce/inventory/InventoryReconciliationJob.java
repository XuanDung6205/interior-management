package org.example.eshop.commerce.inventory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class InventoryReconciliationJob {
    private final InventoryReconciliationService service;
    private final boolean enabled;
    public InventoryReconciliationJob(InventoryReconciliationService service,
            @Value("${commerce.jobs.enabled:true}") boolean jobsEnabled,
            @Value("${commerce.jobs.reconciliation-enabled:true}") boolean reconciliationEnabled) {
        this.service=service;this.enabled=jobsEnabled&&reconciliationEnabled;
    }
    @Scheduled(fixedDelayString="${commerce.jobs.reconciliation-delay-ms:3600000}",
            initialDelayString="${commerce.jobs.reconciliation-initial-delay-ms:300000}")
    public void run() {if(enabled)service.run(null);}
}
