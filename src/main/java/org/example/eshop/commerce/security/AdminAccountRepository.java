package org.example.eshop.commerce.security;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** SQL for staff account administration: search, lock/unlock and STAFF/CUSTOMER role changes. */
@Repository
public class AdminAccountRepository {
    /** roles is a comma-separated list of role codes, or null. */
    public record AccountRow(long id, String username, String fullName, String email, String phone, String status, String roles) {}
    public record LockedAccount(long id, String username, String fullName, String status) {}

    private static final String USER_SELECT = """
            SELECT u.id,u.username,u.full_name,u.email,u.phone,u.status,
                   GROUP_CONCAT(DISTINCT r.code ORDER BY r.code SEPARATOR ',') AS roles
            FROM users u
            LEFT JOIN user_roles ur ON ur.user_id=u.id
            LEFT JOIN roles r ON r.id=ur.role_id
            """;
    private static final String SEARCH = """
            WHERE (:query='' OR LOWER(u.username) LIKE :pattern
                OR LOWER(u.full_name) LIKE :pattern OR LOWER(u.email) LIKE :pattern)
              AND (:status='' OR u.status=:status)
              AND (:role='' OR EXISTS (
                  SELECT 1 FROM user_roles filter_ur
                  JOIN roles filter_r ON filter_r.id=filter_ur.role_id
                  WHERE filter_ur.user_id=u.id AND filter_r.code=:role))
            """;
    private static final RowMapper<AccountRow> ACCOUNT = (rs, row) -> new AccountRow(rs.getLong("id"), rs.getString("username"),
            rs.getString("full_name"), rs.getString("email"), rs.getString("phone"), rs.getString("status"), rs.getString("roles"));

    private final NamedParameterJdbcTemplate jdbc;

    public AdminAccountRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static MapSqlParameterSource search(String query, String role, String status) {
        return new MapSqlParameterSource().addValue("query", query).addValue("pattern", "%" + query + "%")
                .addValue("role", role).addValue("status", status);
    }

    /** query is lower-case, role and status upper-case; empty strings mean no filter. */
    public long countAccounts(String query, String role, String status) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM users u " + SEARCH, search(query, role, status), Long.class);
    }

    public List<AccountRow> findAccounts(String query, String role, String status, int limit, long offset) {
        var params = search(query, role, status).addValue("limit", limit).addValue("offset", offset);
        return jdbc.query(USER_SELECT + SEARCH + " GROUP BY u.id ORDER BY u.id DESC LIMIT :limit OFFSET :offset", params, ACCOUNT);
    }

    public Optional<AccountRow> findAccount(long id) {
        return jdbc.query(USER_SELECT + " WHERE u.id=:id GROUP BY u.id", Map.of("id", id), ACCOUNT).stream().findFirst();
    }

    /** Locks the ADMIN role row so two "lock the last admin" requests serialize. */
    public Optional<Long> lockAdminRoleId() {
        return jdbc.query("SELECT id FROM roles WHERE code='ADMIN' FOR UPDATE", (rs, row) -> rs.getLong(1)).stream().findFirst();
    }

    public Optional<Long> findRoleId(String code) {
        return jdbc.query("SELECT id FROM roles WHERE code=:code", Map.of("code", code), (rs, row) -> rs.getLong("id")).stream().findFirst();
    }

    public Optional<LockedAccount> lockAccount(long id) {
        return jdbc.query("SELECT id,username,full_name,status FROM users WHERE id=:id FOR UPDATE", Map.of("id", id),
                (rs, row) -> new LockedAccount(rs.getLong("id"), rs.getString("username"), rs.getString("full_name"), rs.getString("status")))
                .stream().findFirst();
    }

    public List<String> findRoleCodes(long userId) {
        return jdbc.queryForList("""
                SELECT r.code FROM user_roles ur JOIN roles r ON r.id=ur.role_id
                WHERE ur.user_id=:id
                """, Map.of("id", userId), String.class);
    }

    public List<String> findRoleCodesSorted(long userId) {
        return jdbc.queryForList("""
                SELECT r.code FROM user_roles ur JOIN roles r ON r.id=ur.role_id
                WHERE ur.user_id=:id ORDER BY r.code
                """, Map.of("id", userId), String.class);
    }

    public long countActiveUsersWithRole(long roleId) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM users u
                JOIN user_roles ur ON ur.user_id=u.id
                WHERE ur.role_id=:roleId AND u.status='ACTIVE'
                """, Map.of("roleId", roleId), Long.class);
    }

    public void updateStatus(long userId, String status, LocalDateTime now) {
        jdbc.update("UPDATE users SET status=:status,updated_at=:updatedAt WHERE id=:id", Map.of("status", status, "updatedAt", now, "id", userId));
    }

    /** Replaces the user's STAFF/CUSTOMER role; other roles are kept. */
    public void replaceSwitchableRole(long userId, long roleId) {
        jdbc.update("""
                DELETE FROM user_roles
                WHERE user_id=:id AND role_id IN (
                    SELECT id FROM roles WHERE code IN ('STAFF','CUSTOMER')
                )
                """, Map.of("id", userId));
        jdbc.update("INSERT INTO user_roles(user_id,role_id) VALUES(:userId,:roleId)", Map.of("userId", userId, "roleId", roleId));
    }

    /** Full name, or username when the name is empty. */
    public String findDisplayName(long userId) {
        return jdbc.queryForObject("SELECT COALESCE(full_name,username) FROM users WHERE id=:id", Map.of("id", userId), String.class);
    }

    public void insertUserAudit(long actorId, String actorName, String action, long userId, String beforeData, String afterData,
                                String requestId, LocalDateTime now) {
        jdbc.update("""
                INSERT INTO audit_logs(actor_user_id,actor_name_snapshot,action,entity_type,entity_id,
                                       before_data,after_data,request_id,created_at)
                VALUES(:actorId,:actorName,:action,'USER',:entityId,:beforeData,:afterData,:requestId,:createdAt)
                """, new MapSqlParameterSource().addValue("actorId", actorId).addValue("actorName", actorName).addValue("action", action)
                .addValue("entityId", Long.toString(userId)).addValue("beforeData", beforeData).addValue("afterData", afterData)
                .addValue("requestId", requestId).addValue("createdAt", now));
    }
}
