package org.example.eshop.commerce.security;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
public class GoogleLoginSuccessHandler implements AuthenticationSuccessHandler {
    private final GoogleAccountService accounts;
    private final String frontendUrl;
    private final SecurityContextRepository contexts = new HttpSessionSecurityContextRepository();

    public GoogleLoginSuccessHandler(GoogleAccountService accounts,
                                     @Value("${app.frontend-url:http://127.0.0.1:8080}") String frontendUrl) {
        this.accounts = accounts;
        this.frontendUrl = frontendUrl.replaceAll("/+$", "");
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException, ServletException {
        String outcome = "failed";
        try {
            if (!(authentication.getPrincipal() instanceof OidcUser identity)) {
                throw new IllegalArgumentException("Google OIDC identity is missing.");
            }
            CommerceUserAccount account = accounts.authenticate(identity);
            if (!account.enabled()) {
                outcome = "unavailable";
            } else {
                CommercePrincipal principal = account.principal();
                Authentication local = org.springframework.security.authentication.UsernamePasswordAuthenticationToken
                        .authenticated(principal, null, principal.getAuthorities());
                SecurityContext context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(local);
                SecurityContextHolder.setContext(context);
                contexts.saveContext(context, request, response);
                outcome = "success";
            }
        } catch (GoogleAccountConflictException conflict) {
            outcome = "account-conflict";
        } catch (RuntimeException failure) {
            SecurityContextHolder.clearContext();
            outcome = "failed";
        }
        if (!"success".equals(outcome)) {
            SecurityContextHolder.clearContext();
            contexts.saveContext(SecurityContextHolder.createEmptyContext(), request, response);
        }
        response.sendRedirect("success".equals(outcome)
                ? frontendUrl + "/sale?oauth=success"
                : frontendUrl + "/login?oauth=" + outcome);
    }
}
