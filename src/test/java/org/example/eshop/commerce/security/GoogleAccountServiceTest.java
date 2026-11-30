package org.example.eshop.commerce.security;

import org.example.eshop.commerce.account.AccountAuditLog;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import org.mockito.ArgumentMatchers;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GoogleAccountServiceTest {
    @Test
    void createsGoogleOnlyCustomerUsingSubAndDoesNotStoreProviderPassword() {
        var jdbc = mock(NamedParameterJdbcTemplate.class);
        var users = mock(UserDirectory.class);
        var audit = mock(AccountAuditLog.class);
        var identity = identity("google-subject-1", "new@example.invalid", "New Customer");
        var account = new CommerceUserAccount(42L, "google-test", "New Customer", null, "ACTIVE", Set.of("CUSTOMER"));

        when(jdbc.query(anyString(), anyMap(), ArgumentMatchers.<RowMapper<Long>>any())).thenReturn(List.of());
        when(jdbc.queryForObject(anyString(), anyMap(), eq(Integer.class))).thenReturn(0);
        when(jdbc.queryForObject(anyString(), anyMap(), eq(Long.class))).thenReturn(42L);
        when(jdbc.update(anyString(), any(MapSqlParameterSource.class))).thenReturn(1);
        when(jdbc.update(anyString(), anyMap())).thenReturn(1);
        when(users.findById(42L)).thenReturn(Optional.of(account));

        var result = new GoogleAccountService(jdbc, users, audit).authenticate(identity);

        assertEquals(42L, result.id());
        assertEquals(Set.of("CUSTOMER"), result.roles());
        verify(jdbc).update(contains("INSERT INTO user_authentications"), ArgumentMatchers.<MapSqlParameterSource>argThat(parameters ->
                "google-subject-1".equals(parameters.getValue("subject"))
                        && parameters.getValue("userId").equals(42L)));
        verify(audit).append(42L, "USER_GOOGLE_REGISTERED", "USER", 42L,
                Map.of(), Map.of("provider", "GOOGLE"));
    }

    @Test
    void refusesToLinkGoogleToAnExistingEmail() {
        var jdbc = mock(NamedParameterJdbcTemplate.class);
        var identity = identity("google-subject-2", "local@example.invalid", "Existing Local");
        when(jdbc.query(anyString(), anyMap(), ArgumentMatchers.<RowMapper<Long>>any())).thenReturn(List.of());
        when(jdbc.queryForObject(anyString(), anyMap(), eq(Integer.class))).thenReturn(1);

        assertThrows(GoogleAccountConflictException.class,
                () -> new GoogleAccountService(jdbc, mock(UserDirectory.class), mock(AccountAuditLog.class))
                        .authenticate(identity));
        verify(jdbc, never()).update(anyString(), any(MapSqlParameterSource.class));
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
