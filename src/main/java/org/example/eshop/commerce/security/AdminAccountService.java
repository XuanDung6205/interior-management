package org.example.eshop.commerce.security;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.security.AdminAccountRepository.AccountRow;
import org.example.eshop.commerce.security.AdminAccountRepository.LockedAccount;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class AdminAccountService {
    private static final Set<String> SWITCHABLE_ROLES = Set.of("STAFF", "CUSTOMER");

    private final AdminAccountRepository accounts;
    private final ObjectMapper mapper;
    private final Clock clock;

    public AdminAccountService(AdminAccountRepository accounts, ObjectMapper mapper, Clock clock) {
        this.accounts = accounts;
        this.mapper = mapper;
        this.clock = clock;
    }

    public record Account(long id, String username, String fullName, String email,
                          String phone, String status, List<String> roles) {}
    public record AccountPage(List<Account> items, int page, int size, long totalElements, int totalPages) {}

    @Transactional(readOnly = true)
    public AccountPage list(String query, String role, String status, int page, int size) {
        if (page < 0 || size < 1 || size > 100 || (query != null && query.length() > 150)) {
            throw CommerceException.badRequest("INVALID_PAGINATION", "Trang, số dòng hoặc từ khóa không hợp lệ.");
        }
        String normalizedQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        String normalizedRole = role == null ? "" : role.trim().toUpperCase(Locale.ROOT);
        String normalizedStatus = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        if (!normalizedRole.isEmpty() && !Set.of("ADMIN", "STAFF", "CUSTOMER").contains(normalizedRole)) {
            throw CommerceException.badRequest("INVALID_ROLE", "Vai trò không hợp lệ.");
        }
        if (!normalizedStatus.isEmpty() && !Set.of("ACTIVE", "LOCKED", "DISABLED").contains(normalizedStatus)) {
            throw CommerceException.badRequest("INVALID_STATUS", "Trạng thái không hợp lệ.");
        }

        long total = accounts.countAccounts(normalizedQuery, normalizedRole, normalizedStatus);
        List<Account> items = accounts.findAccounts(normalizedQuery, normalizedRole, normalizedStatus, size, (long) page * size)
                .stream().map(AdminAccountService::account).toList();
        int totalPages = total == 0 ? 0 : (int) ((total + size - 1) / size);
        return new AccountPage(items, page, size, total, totalPages);
    }

    @Transactional
    public Account changeStatus(long targetId, String desiredStatus, long actorId) {
        if (!Set.of("ACTIVE", "LOCKED").contains(desiredStatus == null ? "" : desiredStatus)) {
            throw CommerceException.badRequest("INVALID_STATUS", "Chỉ có thể mở hoặc khóa tài khoản.");
        }

        Long adminRoleId = accounts.lockAdminRoleId()
                .orElseThrow(() -> new IllegalStateException("ADMIN role is unavailable."));

        LockedAccount target = accounts.lockAccount(targetId)
                .orElseThrow(() -> CommerceException.notFound("Không tìm thấy tài khoản."));

        if (desiredStatus.equals(target.status())) return find(targetId);
        if (!Set.of("ACTIVE", "LOCKED").contains(target.status())) {
            throw CommerceException.conflict("ACCOUNT_STATUS_UNSUPPORTED",
                    "Tài khoản đang ở trạng thái không thể mở hoặc khóa từ màn hình này.");
        }
        if ("LOCKED".equals(desiredStatus) && targetId == actorId) {
            throw CommerceException.conflict("CANNOT_LOCK_SELF", "Bạn không thể khóa tài khoản đang đăng nhập.");
        }

        List<String> roles = accounts.findRoleCodes(targetId);
        if ("LOCKED".equals(desiredStatus) && roles.contains("ADMIN")) {
            long activeAdmins = accounts.countActiveUsersWithRole(adminRoleId);
            if (activeAdmins <= 1) {
                throw CommerceException.conflict("LAST_ACTIVE_ADMIN",
                        "Không thể khóa ADMIN hoạt động cuối cùng.");
            }
        }

        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        accounts.updateStatus(targetId, desiredStatus, now);
        String actorName = accounts.findDisplayName(actorId);
        String action = "LOCKED".equals(desiredStatus) ? "USER_ACCOUNT_LOCKED" : "USER_ACCOUNT_UNLOCKED";
        accounts.insertUserAudit(actorId, actorName, action, targetId,
                mapper.writeValueAsString(Map.of("username", target.username(), "status", target.status())),
                mapper.writeValueAsString(Map.of("username", target.username(), "status", desiredStatus)),
                UUID.randomUUID().toString(), now);
        return find(targetId);
    }

    @Transactional
    public Account changeRole(long targetId, String desiredRole, long actorId) {
        String roleCode = desiredRole == null ? "" : desiredRole.trim().toUpperCase(Locale.ROOT);
        if (!SWITCHABLE_ROLES.contains(roleCode)) {
            throw CommerceException.badRequest("INVALID_ROLE", "Chỉ có thể chuyển vai trò STAFF hoặc CUSTOMER.");
        }

        LockedAccount target = accounts.lockAccount(targetId)
                .orElseThrow(() -> CommerceException.notFound("Không tìm thấy tài khoản."));

        List<String> currentRoles = accounts.findRoleCodesSorted(targetId);
        if (currentRoles.contains("ADMIN")) {
            throw CommerceException.conflict("ADMIN_ROLE_IMMUTABLE",
                    "Không thể đổi vai trò của tài khoản ADMIN bằng chức năng này.");
        }
        if (currentRoles.stream().noneMatch(SWITCHABLE_ROLES::contains)) {
            throw CommerceException.conflict("ACCOUNT_ROLE_UNSUPPORTED",
                    "Chỉ có thể chuyển tài khoản STAFF hoặc CUSTOMER.");
        }
        long switchableRoleCount = currentRoles.stream()
                .filter(SWITCHABLE_ROLES::contains)
                .count();
        if (currentRoles.contains(roleCode) && switchableRoleCount == 1) return find(targetId);

        Long roleId = accounts.findRoleId(roleCode)
                .orElseThrow(() -> new IllegalStateException(roleCode + " role is unavailable."));
        accounts.replaceSwitchableRole(targetId, roleId);

        List<String> updatedRoles = currentRoles.stream()
                .filter(role -> !SWITCHABLE_ROLES.contains(role))
                .collect(Collectors.toCollection(ArrayList::new));
        updatedRoles.add(roleCode);
        updatedRoles.sort(String::compareTo);

        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        String actorName = accounts.findDisplayName(actorId);
        accounts.insertUserAudit(actorId, actorName, "USER_ROLE_CHANGED", targetId,
                mapper.writeValueAsString(Map.of("username", target.username(), "roles", currentRoles)),
                mapper.writeValueAsString(Map.of("username", target.username(), "roles", updatedRoles)),
                UUID.randomUUID().toString(), now);
        return find(targetId);
    }

    private Account find(long id) {
        return accounts.findAccount(id).map(AdminAccountService::account)
                .orElseThrow(() -> CommerceException.notFound("Không tìm thấy tài khoản."));
    }

    private static Account account(AccountRow row) {
        List<String> roleList = row.roles() == null || row.roles().isBlank()
                ? List.of() : Arrays.asList(row.roles().split(","));
        return new Account(row.id(), row.username(), row.fullName(), row.email(), row.phone(), row.status(), roleList);
    }
}
