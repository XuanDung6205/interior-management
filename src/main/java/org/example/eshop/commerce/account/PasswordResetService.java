package org.example.eshop.commerce.account;

import org.example.eshop.commerce.common.CommerceException;
import org.springframework.beans.factory.annotation.Value;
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
    private final AccountRepository accounts;
    private final PasswordEncoder passwordEncoder;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final String frontendUrl;

    public PasswordResetService(PasswordResetTokenStore tokens, EmailService emails,
                                AccountRepository accounts, PasswordEncoder passwordEncoder,
                                ObjectMapper mapper, Clock clock,
                                @Value("${app.base-url:http://127.0.0.1:8080}") String frontendUrl) {
        this.tokens = tokens;
        this.emails = emails;
        this.accounts = accounts;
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
        List<Long> owners = accounts.findTokenOwners(tokenHash);
        if (owners.isEmpty()) throw invalidToken();
        long userId = owners.get(0);

        List<String> statuses = accounts.lockUserStatus(userId);
        if (statuses.isEmpty() || !"ACTIVE".equals(statuses.get(0))) throw invalidToken();

        List<AccountRepository.ResetToken> foundTokens = accounts.lockToken(tokenHash, userId);
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        if (foundTokens.isEmpty() || foundTokens.get(0).consumedAt() != null
                || !foundTokens.get(0).expiresAt().isAfter(now)) throw invalidToken();

        accounts.updateLocalPassword(userId, passwordEncoder.encode(newPassword), now);
        accounts.consumeOpenTokens(userId, now);
        accounts.insertAudit(null, null, "USER_PASSWORD_RESET", "USER", Long.toString(userId),
                mapper.writeValueAsString(Map.of("credential", "unchanged")),
                mapper.writeValueAsString(Map.of("credential", "reset")),
                UUID.randomUUID().toString(), now);
    }

    private static CommerceException invalidToken() {
        return CommerceException.badRequest("PASSWORD_RESET_LINK_INVALID",
                "Liên kết đặt lại mật khẩu không hợp lệ hoặc đã hết hạn.");
    }

}
