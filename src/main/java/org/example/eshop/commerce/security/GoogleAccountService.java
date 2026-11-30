package org.example.eshop.commerce.security;

import org.example.eshop.commerce.account.AccountAuditLog;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class GoogleAccountService {
    private final NamedParameterJdbcTemplate jdbc;
    private final UserDirectory users;
    private final AccountAuditLog audit;

    public GoogleAccountService(NamedParameterJdbcTemplate jdbc, UserDirectory users, AccountAuditLog audit) {
        this.jdbc = jdbc;
        this.users = users;
        this.audit = audit;
    }

    @Transactional
    public CommerceUserAccount authenticate(OidcUser identity) {
        String subject = identity.getSubject();
        String email = identity.getClaimAsString("email");
        Object verified = identity.getClaim("email_verified");
        if (subject == null || subject.isBlank() || subject.length() > 255
                || email == null || email.isBlank() || email.length() > 254 || !email.contains("@")
                || !(Boolean.TRUE.equals(verified) || "true".equalsIgnoreCase(String.valueOf(verified)))) {
            throw new IllegalArgumentException("Google did not provide a verified account identity.");
        }
        email = email.trim().toLowerCase(Locale.ROOT);

        List<Long> linkedUserIds = jdbc.query("""
                SELECT user_id FROM user_authentications WHERE provider='GOOGLE' AND provider_user_id=:subject
                """, Map.of("subject", subject), (rs, row) -> rs.getLong("user_id"));
        if (!linkedUserIds.isEmpty()) return account(linkedUserIds.get(0));

        if (jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE LOWER(email)=:email",
                Map.of("email", email), Integer.class) > 0) {
            throw new GoogleAccountConflictException();
        }

        String username = googleUsername(subject);
        String fullName = identity.getClaimAsString("name");
        if (fullName == null || fullName.isBlank()) fullName = email.substring(0, email.indexOf('@'));
        if (fullName.length() > 150) fullName = fullName.substring(0, 150);
        try {
            jdbc.update("INSERT INTO users(username,email,full_name,status) " +
                            "VALUES(:username,:email,:fullName,'ACTIVE')",
                    Map.of("username", username, "email", email, "fullName", fullName));
            Long userId = jdbc.queryForObject("SELECT id FROM users WHERE username=:username",
                    Map.of("username", username), Long.class);
            jdbc.update("""
                    INSERT INTO user_authentications(user_id,provider,provider_user_id,password_hash)
                    VALUES(:userId,'GOOGLE',:subject,NULL)
                    """, new MapSqlParameterSource().addValue("userId", userId).addValue("subject", subject));
            int roleLinked = jdbc.update("""
                    INSERT INTO user_roles(user_id,role_id)
                    SELECT :userId,id FROM roles WHERE code='CUSTOMER'
                    """, Map.of("userId", userId));
            if (roleLinked != 1) throw new IllegalStateException("CUSTOMER role is unavailable.");
            audit.append(userId, "USER_GOOGLE_REGISTERED", "USER", userId,
                    Map.of(), Map.of("provider", "GOOGLE"));
            return account(userId);
        } catch (DuplicateKeyException race) {
            List<Long> winner = jdbc.query("""
                    SELECT user_id FROM user_authentications WHERE provider='GOOGLE' AND provider_user_id=:subject
                    """, Map.of("subject", subject), (rs, row) -> rs.getLong("user_id"));
            if (!winner.isEmpty()) return account(winner.get(0));
            throw new GoogleAccountConflictException();
        }
    }

    private CommerceUserAccount account(long userId) {
        return users.findById(userId).orElseThrow(() -> new IllegalStateException("Google account is unavailable."));
    }

    private static String googleUsername(String subject) {
        String unique = UUID.nameUUIDFromBytes(subject.getBytes(StandardCharsets.UTF_8))
                .toString().replace("-", "").substring(0, 16);
        return "google-" + unique;
    }
}
