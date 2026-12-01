package org.example.eshop.commerce.account;

import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

/** Writes account and address events to the shared append-only audit log. */
@Component
public class AccountAuditLog {
    private final AccountRepository accounts;
    private final ObjectMapper mapper;
    private final Clock clock;

    public AccountAuditLog(AccountRepository accounts, ObjectMapper mapper, Clock clock) {
        this.accounts = accounts;
        this.mapper = mapper;
        this.clock = clock;
    }

    public void append(long actorId, String action, String entityType, long entityId,
                       Map<String, Object> before, Map<String, Object> after) {
        String actorName = accounts.findDisplayName(actorId);
        accounts.insertAudit(actorId, actorName, action, entityType, Long.toString(entityId),
                mapper.writeValueAsString(before), mapper.writeValueAsString(after), UUID.randomUUID().toString(),
                LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
    }
}
