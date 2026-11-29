package org.example.eshop.commerce.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class SePayGatewayJob {
    private final SePayGatewayService service;
    private final boolean jobs;

    public SePayGatewayJob(SePayGatewayService service, @Value("${commerce.jobs.enabled:true}") boolean jobs) {
        this.service = service;
        this.jobs = jobs;
    }

    @Scheduled(fixedDelayString = "60000", initialDelayString = "60000")
    public void run() {
        if (jobs) service.runBatch();
    }
}
