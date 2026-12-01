package org.example.eshop.commerce.account;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * SQL for the signed-in user's own account: profile, local password, password-reset tokens
 * and account audit rows. Methods named lock* use FOR UPDATE inside the caller's transaction.
 */
@Repository
public class AccountRepository {
    public record LocalCredential(String username, String fullName, String passwordHash) {}
    public record ResetCandidate(long id, String email, String status) {}
    public record ResetToken(LocalDateTime expiresAt, LocalDateTime consumedAt) {}

    private final NamedParameterJdbcTemplate jdbc;

    public AccountRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ---- Audit

    /** Full name, or username when the name is empty. */
    public String findDisplayName(long userId) {
        return jdbc.queryForObject("SELECT COALESCE(full_name,username) FROM users WHERE id=:id", Map.of("id", userId), String.class);
    }

    /** actorId and actorName are null for anonymous actions such as a password reset link. */
    public void insertAudit(Long actorId, String actorName, String action, String entityType, String entityId,
                            String beforeData, String afterData, String requestId, LocalDateTime createdAt) {
        jdbc.update("""
                INSERT INTO audit_logs(actor_user_id,actor_name_snapshot,action,entity_type,entity_id,
                                       before_data,after_data,request_id,created_at)
                VALUES(:actorId,:actorName,:action,:entityType,:entityId,:beforeData,:afterData,:requestId,:createdAt)
                """, new MapSqlParameterSource().addValue("actorId", actorId).addValue("actorName", actorName)
                .addValue("action", action).addValue("entityType", entityType).addValue("entityId", entityId)
                .addValue("beforeData", beforeData).addValue("afterData", afterData)
                .addValue("requestId", requestId).addValue("createdAt", createdAt));
    }

    // ---- Profile

    public List<AccountProfileResponse> findProfile(long userId) {
        return jdbc.query("""
                SELECT id,username,full_name,email,phone FROM users WHERE id=:id
                """, Map.of("id", userId), (rs, row) -> new AccountProfileResponse(
                rs.getLong("id"), rs.getString("username"), rs.getString("full_name"),
                rs.getString("email"), rs.getString("phone")));
    }

    /** email must already be lower-case. */
    public boolean emailUsedByAnotherUser(String email, long userId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE LOWER(email)=:email AND id<>:id",
                Map.of("email", email, "id", userId), Integer.class) > 0;
    }

    /** Throws DataIntegrityViolationException when the email is taken concurrently. phone may be null. */
    public void updateProfile(long userId, String fullName, String email, String phone) {
        jdbc.update("""
                UPDATE users SET full_name=:fullName,email=:email,phone=:phone
                WHERE id=:id
                """, new MapSqlParameterSource().addValue("fullName", fullName).addValue("email", email)
                .addValue("phone", phone).addValue("id", userId));
    }

    // ---- Local password

    /** Empty when the user has no local (password) sign-in. */
    public List<LocalCredential> lockLocalCredential(long userId) {
        return jdbc.query("""
                SELECT u.username,u.full_name,a.password_hash FROM users u
                JOIN user_authentications a ON a.user_id=u.id AND a.provider='LOCAL'
                WHERE u.id=:id FOR UPDATE
                """, Map.of("id", userId), (rs, row) -> new LocalCredential(
                rs.getString("username"), rs.getString("full_name"), rs.getString("password_hash")));
    }

    public void updateLocalPassword(long userId, String passwordHash, LocalDateTime now) {
        jdbc.update("UPDATE user_authentications SET password_hash=:passwordHash,updated_at=:updatedAt " +
                        "WHERE user_id=:userId AND provider='LOCAL'",
                Map.of("passwordHash", passwordHash, "updatedAt", now, "userId", userId));
    }

    // ---- Password-reset tokens (only SHA-256 hashes are stored)

    public void deleteExpiredTokens(LocalDateTime now) {
        jdbc.update("DELETE FROM password_reset_tokens WHERE expires_at<=:now", Map.of("now", now));
    }

    /** Local-password account with this email, locked; empty for Google-only or unknown emails. */
    public List<ResetCandidate> lockLocalAccountByEmail(String email) {
        return jdbc.query("""
                SELECT u.id,u.email,u.status FROM users u
                JOIN user_authentications a ON a.user_id=u.id AND a.provider='LOCAL'
                WHERE email=:email FOR UPDATE
                """, Map.of("email", email), (rs, row) -> new ResetCandidate(rs.getLong("id"), rs.getString("email"), rs.getString("status")));
    }

    public Integer countTokensSince(long userId, LocalDateTime cutoff) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM password_reset_tokens
                WHERE user_id=:userId AND created_at>=:cutoff
                """, Map.of("userId", userId, "cutoff", cutoff), Integer.class);
    }

    /** Marks every unused token of the user as used, so only the newest link works. */
    public void consumeOpenTokens(long userId, LocalDateTime now) {
        jdbc.update("""
                UPDATE password_reset_tokens SET consumed_at=:now
                WHERE user_id=:userId AND consumed_at IS NULL
                """, Map.of("now", now, "userId", userId));
    }

    public void insertToken(long userId, String tokenHash, LocalDateTime expiresAt, LocalDateTime createdAt) {
        jdbc.update("""
                INSERT INTO password_reset_tokens(user_id,token_hash,expires_at,created_at)
                VALUES(:userId,:tokenHash,:expiresAt,:createdAt)
                """, Map.of("userId", userId, "tokenHash", tokenHash, "expiresAt", expiresAt, "createdAt", createdAt));
    }

    public void revokeToken(String tokenHash, LocalDateTime now) {
        jdbc.update("""
                UPDATE password_reset_tokens SET consumed_at=:now
                WHERE token_hash=:tokenHash AND consumed_at IS NULL
                """, Map.of("now", now, "tokenHash", tokenHash));
    }

    public List<Long> findTokenOwners(String tokenHash) {
        return jdbc.query("""
                SELECT user_id FROM password_reset_tokens WHERE token_hash=:tokenHash
                """, Map.of("tokenHash", tokenHash), (rs, row) -> rs.getLong("user_id"));
    }

    /** The user's status, locked; empty when the user is gone. */
    public List<String> lockUserStatus(long userId) {
        return jdbc.query("""
                SELECT id,status FROM users WHERE id=:userId FOR UPDATE
                """, Map.of("userId", userId), (rs, row) -> rs.getString("status"));
    }

    public List<ResetToken> lockToken(String tokenHash, long userId) {
        return jdbc.query("""
                SELECT expires_at,consumed_at FROM password_reset_tokens
                WHERE token_hash=:tokenHash AND user_id=:userId FOR UPDATE
                """, Map.of("tokenHash", tokenHash, "userId", userId), (rs, row) -> {
            var expiresAt = rs.getTimestamp("expires_at").toLocalDateTime();
            var consumedAt = rs.getTimestamp("consumed_at");
            return new ResetToken(expiresAt, consumedAt == null ? null : consumedAt.toLocalDateTime());
        });
    }
}
