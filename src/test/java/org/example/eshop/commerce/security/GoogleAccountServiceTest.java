package org.example.eshop.commerce.security;

import org.example.eshop.commerce.account.AccountAuditLog;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GoogleAccountServiceTest {
    @Test
    void createsGoogleOnlyCustomerUsingSubAndDoesNotStoreProviderPassword() {
        var accounts = mock(UserAccountRepository.class);
        var users = mock(UserDirectory.class);
        var audit = mock(AccountAuditLog.class);
        var identity = identity("google-subject-1", "new@example.invalid", "New Customer");
        var account = new CommerceUserAccount(42L, "google-test", "New Customer", null, "ACTIVE", Set.of("CUSTOMER"));

        when(accounts.findUserIdsByGoogleSubject("google-subject-1")).thenReturn(List.of());
        when(accounts.emailExistsIgnoringCase("new@example.invalid")).thenReturn(false);
        when(accounts.findIdByUsername(anyString())).thenReturn(42L);
        when(accounts.addCustomerRole(42L)).thenReturn(1);
        when(users.findById(42L)).thenReturn(Optional.of(account));

        var result = new GoogleAccountService(accounts, users, audit).authenticate(identity);

        assertEquals(42L, result.id());
        assertEquals(Set.of("CUSTOMER"), result.roles());
        verify(accounts).linkGoogleSubject(42L, "google-subject-1");
        verify(accounts, never()).insertLocalCredential(anyLong(), anyString());
        verify(audit).append(42L, "USER_GOOGLE_REGISTERED", "USER", 42L,
                Map.of(), Map.of("provider", "GOOGLE"));
    }

    @Test
    void refusesToLinkGoogleToAnExistingEmail() {
        var accounts = mock(UserAccountRepository.class);
        var identity = identity("google-subject-2", "local@example.invalid", "Existing Local");
        when(accounts.findUserIdsByGoogleSubject("google-subject-2")).thenReturn(List.of());
        when(accounts.emailExistsIgnoringCase("local@example.invalid")).thenReturn(true);

        assertThrows(GoogleAccountConflictException.class,
                () -> new GoogleAccountService(accounts, mock(UserDirectory.class), mock(AccountAuditLog.class))
                        .authenticate(identity));
        verify(accounts, never()).insertGoogleUser(anyString(), anyString(), anyString());
    }

    @Test
    void configuresSpringOidcClientAndDefaultCallbackWithoutPersistingTokens() {
        ClientRegistrationRepository registrations = new GoogleOAuthConfiguration()
                .googleClientRegistrationRepository("client-id", "server-secret", "");
        ClientRegistration google = registrations.findByRegistrationId("google");

        assertEquals("https://accounts.google.com", google.getProviderDetails().getIssuerUri());
        assertEquals("{baseUrl}/login/oauth2/code/{registrationId}", google.getRedirectUri());
        assertTrue(google.getScopes().containsAll(Set.of("openid", "profile", "email")));
    }

    private static OidcUser identity(String sub, String email, String name) {
        OidcUser identity = mock(OidcUser.class);
        when(identity.getSubject()).thenReturn(sub);
        when(identity.getClaimAsString("email")).thenReturn(email);
        when(identity.<Boolean>getClaim("email_verified")).thenReturn(true);
        when(identity.getClaimAsString("name")).thenReturn(name);
        return identity;
    }
}
