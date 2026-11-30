package org.example.eshop.commerce.security;

public class GoogleAccountConflictException extends RuntimeException {
    public GoogleAccountConflictException() {
        super("A local account already uses this email address.");
    }
}
