package org.example.eshop.commerce.account;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.service.EmailDeliveryException;
import org.example.eshop.service.EmailService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class PasswordResetService {
    private final PasswordResetTokenStore tokens;
    private final EmailService emails;
    private final NamedParameterJdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final String frontendUrl;

    public PasswordResetService(PasswordResetTokenStore tokens, EmailService emails,
                                NamedParameterJdbcTemplate jdbc, PasswordEncoder passwordEncoder,
                                ObjectMapper mapper, Clock clock,
                                @Value("${app.frontend-url:http://localhost:5173}") String frontendUrl) {
        this.tokens = tokens;
        this.emails = emails;
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.mapper = mapper;
        this.clock = clock;
        this.frontendUrl = normalizeFrontendUrl(frontendUrl);
    }

    public void request(String email) {
        try {
            emails.ensureConfigured();
        } catch (EmailDeliveryException exception) {
            throw emailUnavailable();
        }
        var delivery = tokens.create(email);
        if (delivery.isEmpty()) return;

        PasswordResetTokenStore.ResetDelivery reset = delivery.get();
        String resetUrl = UriComponentsBuilder.fromUriString(frontendUrl)
                .path("/reset-password")
                .queryParam("token", reset.token())
                .build().encode().toUriString();
        try {
            emails.sendPasswordResetEmail(reset.email(), resetUrl);
        } catch (EmailDeliveryException exception) {
            tokens.revoke(reset.tokenHash());
            throw emailUnavailable();
        }
    }

    private static CommerceException emailUnavailable() {
        return CommerceException.unavailable("EMAIL_DELIVERY_FAILED",
                "Không gửi được email đặt lại mật khẩu. Vui lòng thử lại sau.");
    }

    private static String normalizeFrontendUrl(String frontendUrl) {
        if (frontendUrl == null || frontendUrl.isBlank()) {
            throw new IllegalArgumentException("The frontend base URL must be configured.");
        }
        String normalized = frontendUrl.trim();
        URI uri = URI.create(normalized);
        if (!uri.isAbsolute() || uri.getHost() == null || uri.getUserInfo() != null
                || uri.getQuery() != null || uri.getFragment() != null
                || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
            throw new IllegalArgumentException("The frontend base URL must be an absolute HTTP(S) URL without query or fragment.");
        }
        while (normalized.endsWith("/")) normalized = normalized.substring(0, normalized.length() - 1);
        return normalized;
    }

    @Transactional
    public void reset(PasswordResetRequest request) {
        if (request == null) {
            throw CommerceException.badRequest("INVALID_REQUEST", "Vui lòng nhập thông tin đặt lại mật khẩu.");
        }

        String token = request.token();
        String newPassword = request.newPassword();
        var errors = new LinkedHashMap<String, String>();
        if (token == null || token.isBlank() || token.length() > 200) {
            errors.put("token", "Liên kết đặt lại mật khẩu không hợp lệ hoặc đã hết hạn.");
        }
        if (newPassword == null || newPassword.length() < 8
                || newPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
            errors.put("newPassword", "Mật khẩu mới cần ít nhất 8 ký tự và tối đa 72 byte.");
        }
        if (request.confirmPassword() == null || !request.confirmPassword().equals(newPassword)) {
            errors.put("confirmPassword", "Mật khẩu nhập lại chưa khớp.");
        }
        if (!errors.isEmpty()) {
            throw CommerceException.invalid("Vui lòng kiểm tra thông tin đặt lại mật khẩu.", errors);
        }

        String tokenHash = PasswordResetTokenStore.hash(token);
        List<Long> owners = jdbc.query("""
                        SELECT user_id FROM password_reset_tokens WHERE token_hash=:tokenHash
                        """, Map.of("tokenHash", tokenHash), (rs, row) -> rs.getLong("user_id"));
        if (owners.isEmpty()) throw invalidToken();
        long userId = owners.get(0);

        List<ResetAccount> accounts = jdbc.query("""
                        SELECT id,status FROM users WHERE id=:userId FOR UPDATE
                        """, Map.of("userId", userId), (rs, row) -> new ResetAccount(
                rs.getLong("id"), rs.getString("status")));
        if (accounts.isEmpty() || !"ACTIVE".equals(accounts.get(0).status())) throw invalidToken();
        ResetAccount account = accounts.get(0);

        List<ResetToken> foundTokens = jdbc.query("""
                        SELECT expires_at,consumed_at FROM password_reset_tokens
                        WHERE token_hash=:tokenHash AND user_id=:userId FOR UPDATE
                        """, Map.of("tokenHash", tokenHash, "userId", userId), (rs, row) -> {
            var expiresAt = rs.getTimestamp("expires_at").toLocalDateTime();
            var consumedAt = rs.getTimestamp("consumed_at");
            return new ResetToken(expiresAt, consumedAt == null ? null : consumedAt.toLocalDateTime());
        });
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        if (foundTokens.isEmpty() || foundTokens.get(0).consumedAt() != null
                || !foundTokens.get(0).expiresAt().isAfter(now)) throw invalidToken();

        jdbc.update("UPDATE users SET password_hash=:passwordHash,updated_at=:updatedAt WHERE id=:userId",
                Map.of("passwordHash", passwordEncoder.encode(newPassword), "updatedAt", now, "userId", userId));
        jdbc.update("""
                        UPDATE password_reset_tokens SET consumed_at=:now
                        WHERE user_id=:userId AND consumed_at IS NULL
                        """, Map.of("now", now, "userId", userId));
        jdbc.update("""
                        INSERT INTO audit_logs(actor_user_id,actor_name_snapshot,action,entity_type,entity_id,
                                               before_data,after_data,request_id,created_at)
                        VALUES(NULL,NULL,'USER_PASSWORD_RESET','USER',:entityId,
                               :beforeData,:afterData,:requestId,:createdAt)
                        """,
                new MapSqlParameterSource()
                        .addValue("entityId", Long.toString(userId))
                        .addValue("beforeData", mapper.writeValueAsString(Map.of("credential", "unchanged")))
                        .addValue("afterData", mapper.writeValueAsString(Map.of("credential", "reset")))
                        .addValue("requestId", UUID.randomUUID().toString())
                        .addValue("createdAt", now));
    }

    private static CommerceException invalidToken() {
        return CommerceException.badRequest("PASSWORD_RESET_LINK_INVALID",
                "Liên kết đặt lại mật khẩu không hợp lệ hoặc đã hết hạn.");
    }

    private record ResetAccount(long id, String status) {}
    private record ResetToken(LocalDateTime expiresAt, LocalDateTime consumedAt) {}
}
