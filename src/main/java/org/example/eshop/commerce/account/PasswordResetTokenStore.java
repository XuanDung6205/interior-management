package org.example.eshop.commerce.account;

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
    private final AccountRepository accounts;
    private final Clock clock;

    public PasswordResetTokenStore(AccountRepository accounts, Clock clock) {
        this.accounts = accounts;
        this.clock = clock;
    }

    @Transactional
    public Optional<ResetDelivery> create(String requestedEmail) {
        String email = requestedEmail == null ? "" : requestedEmail.trim().toLowerCase(Locale.ROOT);
        if (email.length() > 254 || !EMAIL.matcher(email).matches()) return Optional.empty();

        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        accounts.deleteExpiredTokens(now);
        List<AccountRepository.ResetCandidate> candidates = accounts.lockLocalAccountByEmail(email);
        if (candidates.isEmpty() || !"ACTIVE".equals(candidates.get(0).status())) return Optional.empty();

        AccountRepository.ResetCandidate account = candidates.get(0);
        Integer recentRequests = accounts.countTokensSince(account.id(), now.minusMinutes(1));
        if (recentRequests != null && recentRequests > 0) return Optional.empty();

        byte[] randomToken = new byte[32];
        RANDOM.nextBytes(randomToken);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(randomToken);
        String tokenHash = hash(token);

        accounts.consumeOpenTokens(account.id(), now);
        accounts.insertToken(account.id(), tokenHash, now.plusMinutes(30), now);
        return Optional.of(new ResetDelivery(account.email(), token, tokenHash));
    }

    @Transactional
    public void revoke(String tokenHash) {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        accounts.revokeToken(tokenHash, now);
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

}
