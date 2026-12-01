package org.example.eshop.commerce.security;

import org.example.eshop.commerce.account.AccountPasswordRequest;
import org.example.eshop.commerce.account.AccountPasswordService;
import org.example.eshop.commerce.account.AccountRepository;
import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.security.AdminAccountRepository.LockedAccount;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Account security rules with the database replaced by mocked repositories. */
class AccountRulesUnitTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC);

    private AdminAccountService admin(AdminAccountRepository accounts) {
        when(accounts.lockAdminRoleId()).thenReturn(Optional.of(1L));
        return new AdminAccountService(accounts, new ObjectMapper(), clock);
    }

    @Test void theLastActiveAdminCannotBeLocked() {
        var accounts = mock(AdminAccountRepository.class);
        when(accounts.lockAccount(5L)).thenReturn(Optional.of(new LockedAccount(5L, "admin", "Admin", "ACTIVE")));
        when(accounts.findRoleCodes(5L)).thenReturn(List.of("ADMIN"));
        when(accounts.countActiveUsersWithRole(1L)).thenReturn(1L);

        var error = assertThrows(CommerceException.class, () -> admin(accounts).changeStatus(5L, "LOCKED", 9L));
        assertEquals("LAST_ACTIVE_ADMIN", error.getCode());
        verify(accounts, never()).updateStatus(anyLong(), any(), any());
    }

    @Test void staffCannotLockTheirOwnAccount() {
        var accounts = mock(AdminAccountRepository.class);
        when(accounts.lockAccount(9L)).thenReturn(Optional.of(new LockedAccount(9L, "staff", "Staff", "ACTIVE")));

        var error = assertThrows(CommerceException.class, () -> admin(accounts).changeStatus(9L, "LOCKED", 9L));
        assertEquals("CANNOT_LOCK_SELF", error.getCode());
    }

    @Test void adminRoleCannotBeChangedFromTheRoleScreen() {
        var accounts = mock(AdminAccountRepository.class);
        when(accounts.lockAccount(5L)).thenReturn(Optional.of(new LockedAccount(5L, "admin", "Admin", "ACTIVE")));
        when(accounts.findRoleCodesSorted(5L)).thenReturn(List.of("ADMIN"));

        var error = assertThrows(CommerceException.class, () -> admin(accounts).changeRole(5L, "CUSTOMER", 9L));
        assertEquals("ADMIN_ROLE_IMMUTABLE", error.getCode());
        verify(accounts, never()).replaceSwitchableRole(anyLong(), anyLong());
    }

    @Test void passwordIsNotChangedWhenTheCurrentPasswordIsWrong() {
        var accounts = mock(AccountRepository.class);
        var encoder = new BCryptPasswordEncoder(4);
        when(accounts.lockLocalCredential(42L)).thenReturn(List.of(new AccountRepository.LocalCredential("customer", "Khách", encoder.encode("dung-mat-khau"))));
        var service = new AccountPasswordService(accounts, encoder, new ObjectMapper(), clock);

        assertThrows(CommerceException.class, () -> service.change(42L, new AccountPasswordRequest("sai-mat-khau", "mat-khau-moi-1", "mat-khau-moi-1")));
        verify(accounts, never()).updateLocalPassword(anyLong(), any(), any());
    }
}
