package org.example.eshop.commerce.security;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.account.AccountAuditLog;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class RegistrationService {
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9._-]{3,50}");
    private static final Pattern EMAIL = Pattern.compile("[^\\s@]+@[^\\s@]+\\.[^\\s@]+");
    private static final Pattern PHONE = Pattern.compile("[+0-9 .()\\-]{0,30}");
    private final UserAccountRepository accounts;
    private final PasswordEncoder passwords;
    private final AccountAuditLog audit;

    public RegistrationService(UserAccountRepository accounts, PasswordEncoder passwords, AccountAuditLog audit) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.audit = audit;
    }

    public record Request(String username, String email, String fullName, String phone,
                          String password, String confirmPassword) {
        @Override
        public String toString() {
            return "RegistrationRequest[username=" + username + ", email=" + email + ", password=redacted]";
        }
    }
    public record Result(long id, String username, String email, String fullName) {}

    @Transactional
    public Result register(Request request) {
        if (request == null) throw CommerceException.badRequest("INVALID_REQUEST", "Please enter your account details.");
        String username = trim(request.username());
        String email = trim(request.email()).toLowerCase(Locale.ROOT);
        String fullName = trim(request.fullName());
        String phone = trim(request.phone());
        String password = request.password();
        var errors = new LinkedHashMap<String, String>();
        if (!USERNAME.matcher(username).matches()) errors.put("username", "Dùng 3–50 ký tự chữ, số, dấu chấm, gạch dưới hoặc gạch ngang.");
        if (email.length() > 254 || !EMAIL.matcher(email).matches()) errors.put("email", "Nhập email hợp lệ (tối đa 254 ký tự).");
        if (fullName.length() < 2 || fullName.length() > 150) errors.put("fullName", "Họ tên cần từ 2 đến 150 ký tự.");
        if (!PHONE.matcher(phone).matches()) errors.put("phone", "Số điện thoại không hợp lệ.");
        if (password == null || password.length() < 8 || password.getBytes(StandardCharsets.UTF_8).length > 72)
            errors.put("password", "Mật khẩu cần ít nhất 8 ký tự và tối đa 72 byte.");
        if (request.confirmPassword() == null || !request.confirmPassword().equals(password))
            errors.put("confirmPassword", "Mật khẩu nhập lại chưa khớp.");
        if (!errors.isEmpty()) throw CommerceException.invalid("Vui lòng kiểm tra thông tin đăng ký.", errors);

        var existing = existingFields(username, email);
        if (!existing.isEmpty()) throw CommerceException.conflict("ACCOUNT_EXISTS", "Tên đăng nhập hoặc email đã được sử dụng.", existing);
        try {
            accounts.insertLocalUser(username, email, fullName, phone.isEmpty() ? null : phone);
        } catch (DuplicateKeyException duplicate) {
            var raced = existingFields(username, email);
            if (raced.isEmpty()) throw duplicate;
            throw CommerceException.conflict("ACCOUNT_EXISTS", "Tên đăng nhập hoặc email đã được sử dụng.", raced);
        }
        int linked = accounts.addCustomerRoleByUsername(username);
        if (linked != 1) throw new IllegalStateException("CUSTOMER role is unavailable.");
        Long id = accounts.findIdByUsername(username);
        accounts.insertLocalCredential(id, passwords.encode(password));
        audit.append(id, "USER_REGISTERED", "USER", id, Map.of(), Map.of("status", "ACTIVE"));
        return new Result(id, username, email, fullName);
    }

    private Map<String, String> existingFields(String username, String email) {
        var errors = new LinkedHashMap<String, String>();
        if (accounts.usernameExists(username))
            errors.put("username", "Tên đăng nhập đã được sử dụng.");
        if (accounts.emailExists(email))
            errors.put("email", "Email đã được sử dụng.");
        return errors;
    }

    private static String trim(String value) { return value == null ? "" : value.trim(); }
}
