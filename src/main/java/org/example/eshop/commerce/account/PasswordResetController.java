package org.example.eshop.commerce.account;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/session/password")
public class PasswordResetController {
    private static final String GENERIC_MESSAGE =
            "Nếu email có tài khoản đang hoạt động, hướng dẫn đặt lại mật khẩu sẽ được gửi đến hộp thư.";
    private final PasswordResetService passwords;

    public PasswordResetController(PasswordResetService passwords) {
        this.passwords = passwords;
    }

    public record RequestAccepted(String message) {}

    @PostMapping("/forgot")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public RequestAccepted forgot(@RequestBody PasswordForgotRequest request) {
        passwords.request(request == null ? null : request.email());
        return new RequestAccepted(GENERIC_MESSAGE);
    }

    @PostMapping("/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(@RequestBody PasswordResetRequest request) {
        passwords.reset(request);
    }
}
