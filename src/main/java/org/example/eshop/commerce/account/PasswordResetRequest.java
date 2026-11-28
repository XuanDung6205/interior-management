package org.example.eshop.commerce.account;

public record PasswordResetRequest(String token, String newPassword, String confirmPassword) {}
