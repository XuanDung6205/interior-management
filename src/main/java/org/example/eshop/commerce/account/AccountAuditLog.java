package org.example.eshop.commerce.account;

import org.springframework.jdbc.core.JdbcTemplate;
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
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Clock clock;

    public AccountAuditLog(JdbcTemplate jdbc, ObjectMapper mapper, Clock clock) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.clock = clock;
    }

    public void append(long actorId, String action, String entityType, long entityId,
                       Map<String, Object> before, Map<String, Object> after) {
        String actorName = jdbc.queryForObject(
                "SELECT COALESCE(full_name,username) FROM users WHERE id=?", String.class, actorId);
        jdbc.update("""
                INSERT INTO audit_logs(actor_user_id,actor_name_snapshot,action,entity_type,entity_id,
                                       before_data,after_data,request_id,created_at)
                VALUES(?,?,?,?,?,?,?,?,?)
                """, actorId, actorName, action, entityType, Long.toString(entityId),
                mapper.writeValueAsString(before), mapper.writeValueAsString(after), UUID.randomUUID().toString(),
                LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
    }
}
