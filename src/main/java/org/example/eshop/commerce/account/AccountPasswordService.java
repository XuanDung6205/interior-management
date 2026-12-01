package org.example.eshop.commerce.account;

import org.example.eshop.commerce.common.CommerceException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AccountPasswordService {
    private final AccountRepository accounts;
    private final PasswordEncoder passwordEncoder;
    private final ObjectMapper mapper;
    private final Clock clock;

    public AccountPasswordService(AccountRepository accounts, PasswordEncoder passwordEncoder,
                                  ObjectMapper mapper, Clock clock) {
        this.accounts = accounts;
        this.passwordEncoder = passwordEncoder;
        this.mapper = mapper;
        this.clock = clock;
    }

    @Transactional
    public void change(long userId, AccountPasswordRequest request) {
        if (request == null) {
            throw CommerceException.badRequest("INVALID_REQUEST", "Vui lòng nhập thông tin đổi mật khẩu.");
        }

        String currentPassword = request.currentPassword();
        String newPassword = request.newPassword();
        var errors = new LinkedHashMap<String, String>();
        if (currentPassword == null || currentPassword.isEmpty()) {
            errors.put("currentPassword", "Vui lòng nhập mật khẩu hiện tại.");
        } else if (currentPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
            errors.put("currentPassword", "Mật khẩu hiện tại không hợp lệ.");
        }
        if (newPassword == null || newPassword.length() < 8
                || newPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
            errors.put("newPassword", "Mật khẩu mới cần ít nhất 8 ký tự và tối đa 72 byte.");
        }
        if (request.confirmPassword() == null || !request.confirmPassword().equals(newPassword)) {
            errors.put("confirmPassword", "Mật khẩu nhập lại chưa khớp.");
        }
        if (!errors.isEmpty()) {
            throw CommerceException.invalid("Vui lòng kiểm tra thông tin mật khẩu.", errors);
        }

        List<AccountRepository.LocalCredential> credentials = accounts.lockLocalCredential(userId);
        if (credentials.isEmpty()) throw CommerceException.notFound("ACCOUNT_NOT_FOUND", "Không tìm thấy tài khoản.");
        AccountRepository.LocalCredential account = credentials.get(0);

        if (!passwordEncoder.matches(currentPassword, account.passwordHash())) {
            throw CommerceException.invalid("Mật khẩu hiện tại không đúng.",
                    Map.of("currentPassword", "Mật khẩu hiện tại không đúng."));
        }
        if (passwordEncoder.matches(newPassword, account.passwordHash())) {
            throw CommerceException.invalid("Mật khẩu mới phải khác mật khẩu hiện tại.",
                    Map.of("newPassword", "Mật khẩu mới phải khác mật khẩu hiện tại."));
        }

        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        accounts.updateLocalPassword(userId, passwordEncoder.encode(newPassword), now);
        accounts.insertAudit(userId, account.fullName() == null ? account.username() : account.fullName(),
                "USER_PASSWORD_CHANGED", "USER", Long.toString(userId),
                mapper.writeValueAsString(Map.of("credential", "unchanged")),
                mapper.writeValueAsString(Map.of("credential", "changed")),
                UUID.randomUUID().toString(), now);
    }

}
