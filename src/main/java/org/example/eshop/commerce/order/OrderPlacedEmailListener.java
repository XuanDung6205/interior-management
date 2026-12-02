package org.example.eshop.commerce.order;

import org.example.eshop.commerce.account.EmailService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class OrderPlacedEmailListener {
    private static final Logger LOGGER = LoggerFactory.getLogger(OrderPlacedEmailListener.class);
    private final EmailService emails;

    public OrderPlacedEmailListener(EmailService emails) {
        this.emails = emails;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void send(OrderPlacedEmailEvent event) {
        try {
            emails.sendOrderPlacedEmail(event.recipient(), event.customerName(), event.order());
        } catch (RuntimeException exception) {
            LOGGER.warn("Order confirmation email could not be sent for order {}.", event.order().get("orderNumber"));
        }
    }
}
