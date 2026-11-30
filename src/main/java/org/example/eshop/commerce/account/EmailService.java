package org.example.eshop.commerce.account;

import com.resend.Resend;
import com.resend.core.exception.ResendException;
import com.resend.services.emails.model.CreateEmailOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class EmailService {
    private static final Logger LOGGER = LoggerFactory.getLogger(EmailService.class);
    private final String apiKey;
    private final String sender;

    public EmailService(@Value("${resend.api-key:}") String apiKey,
                        @Value("${resend.from-email:onboarding@resend.dev}") String sender) {
        this.apiKey = apiKey;
        this.sender = sender;
    }

    public void ensureConfigured() {
        if (apiKey == null || apiKey.isBlank()) {
            LOGGER.error("Resend API key is not configured; password reset email was not sent.");
            throw new EmailDeliveryException("Email delivery is not configured.");
        }
    }

    public void sendPasswordResetEmail(String recipient, String resetUrl) {
        ensureConfigured();

        var options = CreateEmailOptions.builder()
                .from(sender)
                .to(recipient)
                .subject("Đặt lại mật khẩu Nếp Nhà")
                .html("""
                        <div style="font-family:Arial,sans-serif;line-height:1.6;color:#24221e">
                          <h2>Đặt lại mật khẩu</h2>
                          <p>Chúng tôi nhận được yêu cầu đặt lại mật khẩu cho tài khoản Nếp Nhà của bạn.</p>
                          <p><a href="%s">Đặt mật khẩu mới</a></p>
                          <p>Liên kết chỉ dùng một lần và hết hạn sau 30 phút. Nếu bạn không yêu cầu, hãy bỏ qua email này.</p>
                          <p>Nếu nút không hoạt động, mở liên kết này:<br><a href="%s">%s</a></p>
                        </div>
                        """.formatted(escapeHtml(resetUrl), escapeHtml(resetUrl), escapeHtml(resetUrl)))
                .build();

        try {
            new Resend(apiKey).emails().send(options);
        } catch (ResendException exception) {
            LOGGER.error("Resend failed to deliver a password reset email.");
            throw new EmailDeliveryException("Email delivery failed.", exception);
        }
    }

    private static String escapeHtml(String value) {
        return value.replace("&", "&amp;").replace("\"", "&quot;")
                .replace("<", "&lt;").replace(">", "&gt;");
    }
}
