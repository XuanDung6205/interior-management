package org.example.eshop.commerce.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Set;

/** Which methods may start a new payment. Older manual bank transfers and webhook QR payments stay readable and confirmable. */
@Component
public class PaymentMethodRules {
    private final boolean acceptNewBankTransfer, acceptNewWebhookQr;

    public PaymentMethodRules(@Value("${commerce.payments.bank.accept-new:false}") boolean acceptNewBankTransfer,
            @Value("${commerce.payments.sepay.accept-new:false}") boolean acceptNewWebhookQr) {
        this.acceptNewBankTransfer = acceptNewBankTransfer;
        this.acceptNewWebhookQr = acceptNewWebhookQr;
    }

    public boolean allowsNew(String method) {
        if (method == null) return false;
        return Set.of("COD", "ONLINE").contains(method) || acceptNewBankTransfer && method.equals("BANK_TRANSFER")
                || acceptNewWebhookQr && method.equals("SEPAY");
    }
}
