package org.example.eshop.commerce.security;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/** SQL for creating customer accounts: local registration and first Google sign-in. */
@Repository
public class UserAccountRepository {
    private final NamedParameterJdbcTemplate jdbc;

    public UserAccountRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean usernameExists(String username) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE username=:username", Map.of("username", username), Integer.class) > 0;
    }

    public boolean emailExists(String email) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email=:email", Map.of("email", email), Integer.class) > 0;
    }

    public boolean emailExistsIgnoringCase(String lowerCaseEmail) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE LOWER(email)=:email", Map.of("email", lowerCaseEmail), Integer.class) > 0;
    }

    public Long findIdByUsername(String username) {
        return jdbc.queryForObject("SELECT id FROM users WHERE username=:username", Map.of("username", username), Long.class);
    }

    /** Throws DuplicateKeyException when the username or email is taken. phone may be null. */
    public void insertLocalUser(String username, String email, String fullName, String phone) {
        jdbc.update("INSERT INTO users(username,email,full_name,phone,status) VALUES(:username,:email,:fullName,:phone,'ACTIVE')",
                new MapSqlParameterSource().addValue("username", username).addValue("email", email)
                        .addValue("fullName", fullName).addValue("phone", phone));
    }

    /** Returns rows changed (1 when the CUSTOMER role exists). */
    public int addCustomerRoleByUsername(String username) {
        return jdbc.update("INSERT INTO user_roles(user_id,role_id) SELECT u.id,r.id FROM users u JOIN roles r ON r.code='CUSTOMER' WHERE u.username=:username",
                Map.of("username", username));
    }

    /** Stores only the password hash, never the password. */
    public void insertLocalCredential(long userId, String passwordHash) {
        jdbc.update("INSERT INTO user_authentications(user_id,provider,provider_user_id,password_hash) " +
                        "VALUES(:id,'LOCAL',:providerUserId,:passwordHash)",
                Map.of("id", userId, "providerUserId", Long.toString(userId), "passwordHash", passwordHash));
    }

    /** Users linked to this Google subject ("sub" claim); at most one. */
    public List<Long> findUserIdsByGoogleSubject(String subject) {
        return jdbc.query("""
                SELECT user_id FROM user_authentications WHERE provider='GOOGLE' AND provider_user_id=:subject
                """, Map.of("subject", subject), (rs, row) -> rs.getLong("user_id"));
    }

    /** Throws DuplicateKeyException when the username or email is taken. */
    public void insertGoogleUser(String username, String email, String fullName) {
        jdbc.update("INSERT INTO users(username,email,full_name,status) " +
                        "VALUES(:username,:email,:fullName,'ACTIVE')",
                Map.of("username", username, "email", email, "fullName", fullName));
    }

    /** Google accounts have no password: the provider proves identity. */
    public void linkGoogleSubject(long userId, String subject) {
        jdbc.update("""
                INSERT INTO user_authentications(user_id,provider,provider_user_id,password_hash)
                VALUES(:userId,'GOOGLE',:subject,NULL)
                """, new MapSqlParameterSource().addValue("userId", userId).addValue("subject", subject));
    }

    /** Returns rows changed (1 when the CUSTOMER role exists). */
    public int addCustomerRole(long userId) {
        return jdbc.update("""
                INSERT INTO user_roles(user_id,role_id)
                SELECT :userId,id FROM roles WHERE code='CUSTOMER'
                """, Map.of("userId", userId));
    }
}
