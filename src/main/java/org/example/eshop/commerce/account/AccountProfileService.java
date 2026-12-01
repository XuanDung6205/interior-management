package org.example.eshop.commerce.account;

import org.example.eshop.commerce.common.CommerceException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class AccountProfileService {
    private final AccountRepository accounts;
    private final AccountAuditLog audit;

    public AccountProfileService(AccountRepository accounts, AccountAuditLog audit) {
        this.accounts = accounts;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public AccountProfileResponse get(long userId) {
        return find(userId);
    }

    @Transactional
    public AccountProfileResponse update(long userId, AccountProfileRequest request) {
        AccountProfileResponse before = find(userId);
        if (request == null) {
            throw CommerceException.badRequest("VALIDATION_ERROR", "Thông tin hồ sơ không hợp lệ.");
        }
        String fullName = request.fullName().trim();
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        String phone = request.phone() == null || request.phone().isBlank() ? null : request.phone().trim();
        if (accounts.emailUsedByAnotherUser(email, userId)) {
            throw CommerceException.conflict("ACCOUNT_EMAIL_EXISTS", "Email đã được sử dụng.",
                    Map.of("email", "Email đã được sử dụng."));
        }
        try {
            accounts.updateProfile(userId, fullName, email, phone);
        } catch (DataIntegrityViolationException exception) {
            throw CommerceException.conflict("ACCOUNT_EMAIL_EXISTS", "Email đã được sử dụng.",
                    Map.of("email", "Email đã được sử dụng."));
        }
        AccountProfileResponse after = find(userId);
        var changed = new java.util.ArrayList<String>();
        if (!java.util.Objects.equals(before.fullName(), after.fullName())) changed.add("fullName");
        if (!java.util.Objects.equals(before.email(), after.email())) changed.add("email");
        if (!java.util.Objects.equals(before.phone(), after.phone())) changed.add("phone");
        if (!changed.isEmpty()) audit.append(userId, "USER_PROFILE_UPDATED", "USER", userId,
                Map.of("changedFields", changed), Map.of("changedFields", changed));
        return after;
    }

    private AccountProfileResponse find(long userId) {
        List<AccountProfileResponse> profiles = accounts.findProfile(userId);
        if (profiles.isEmpty()) throw CommerceException.notFound("ACCOUNT_NOT_FOUND", "Không tìm thấy tài khoản.");
        return profiles.get(0);
    }
}
