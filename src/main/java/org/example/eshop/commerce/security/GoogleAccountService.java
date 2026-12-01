package org.example.eshop.commerce.security;

import org.example.eshop.commerce.account.AccountAuditLog;
import org.springframework.dao.DuplicateKeyException;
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
    private final UserAccountRepository accounts;
    private final UserDirectory users;
    private final AccountAuditLog audit;

    public GoogleAccountService(UserAccountRepository accounts, UserDirectory users, AccountAuditLog audit) {
        this.accounts = accounts;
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

        List<Long> linkedUserIds = accounts.findUserIdsByGoogleSubject(subject);
        if (!linkedUserIds.isEmpty()) return account(linkedUserIds.get(0));

        if (accounts.emailExistsIgnoringCase(email)) {
            throw new GoogleAccountConflictException();
        }

        String username = googleUsername(subject);
        String fullName = identity.getClaimAsString("name");
        if (fullName == null || fullName.isBlank()) fullName = email.substring(0, email.indexOf('@'));
        if (fullName.length() > 150) fullName = fullName.substring(0, 150);
        try {
            accounts.insertGoogleUser(username, email, fullName);
            Long userId = accounts.findIdByUsername(username);
            accounts.linkGoogleSubject(userId, subject);
            int roleLinked = accounts.addCustomerRole(userId);
            if (roleLinked != 1) throw new IllegalStateException("CUSTOMER role is unavailable.");
            audit.append(userId, "USER_GOOGLE_REGISTERED", "USER", userId,
                    Map.of(), Map.of("provider", "GOOGLE"));
            return account(userId);
        } catch (DuplicateKeyException race) {
            List<Long> winner = accounts.findUserIdsByGoogleSubject(subject);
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
