package org.example.eshop.commerce.account;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
public class PasswordResetTokenStore {
    private static final Pattern EMAIL = Pattern.compile("[^\\s@]+@[^\\s@]+\\.[^\\s@]+");
    private static final SecureRandom RANDOM = new SecureRandom();
    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;

    public PasswordResetTokenStore(NamedParameterJdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional
    public Optional<ResetDelivery> create(String requestedEmail) {
        String email = requestedEmail == null ? "" : requestedEmail.trim().toLowerCase(Locale.ROOT);
        if (email.length() > 254 || !EMAIL.matcher(email).matches()) return Optional.empty();

        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        jdbc.update("DELETE FROM password_reset_tokens WHERE expires_at<=:now", Map.of("now", now));
        List<Account> accounts = jdbc.query("""
                        SELECT u.id,u.email,u.status FROM users u
                        JOIN user_authentications a ON a.user_id=u.id AND a.provider='LOCAL'
                        WHERE email=:email FOR UPDATE
                        """, Map.of("email", email), (rs, row) ->
                new Account(rs.getLong("id"), rs.getString("email"), rs.getString("status")));
        if (accounts.isEmpty() || !"ACTIVE".equals(accounts.get(0).status())) return Optional.empty();

        Account account = accounts.get(0);
        Integer recentRequests = jdbc.queryForObject("""
                        SELECT COUNT(*) FROM password_reset_tokens
                        WHERE user_id=:userId AND created_at>=:cutoff
                        """, Map.of("userId", account.id(), "cutoff", now.minusMinutes(1)), Integer.class);
        if (recentRequests != null && recentRequests > 0) return Optional.empty();

        byte[] randomToken = new byte[32];
        RANDOM.nextBytes(randomToken);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(randomToken);
        String tokenHash = hash(token);

        jdbc.update("""
                        UPDATE password_reset_tokens SET consumed_at=:now
                        WHERE user_id=:userId AND consumed_at IS NULL
                        """, Map.of("now", now, "userId", account.id()));
        jdbc.update("""
                        INSERT INTO password_reset_tokens(user_id,token_hash,expires_at,created_at)
                        VALUES(:userId,:tokenHash,:expiresAt,:createdAt)
                        """, Map.of("userId", account.id(), "tokenHash", tokenHash,
                "expiresAt", now.plusMinutes(30), "createdAt", now));
        return Optional.of(new ResetDelivery(account.email(), token, tokenHash));
    }

    @Transactional
    public void revoke(String tokenHash) {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        jdbc.update("""
                        UPDATE password_reset_tokens SET consumed_at=:now
                        WHERE token_hash=:tokenHash AND consumed_at IS NULL
                        """, Map.of("now", now, "tokenHash", tokenHash));
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable.", exception);
        }
    }

    public record ResetDelivery(String email, String token, String tokenHash) {}

    private record Account(long id, String email, String status) {}
}
