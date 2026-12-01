package org.example.eshop.commerce.cart;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;

/**
 * Native SQL that JPA cannot express: an upsert on the unique "one active cart per owner" key.
 * Kept on JDBC so it does not flush the JPA persistence context, exactly as before.
 */
@Repository
public class ActiveCartRowRepository {
    private final JdbcTemplate jdbc;

    public ActiveCartRowRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Creates the owner's active cart, or touches the existing one. Either way the row lock on the
     * owner key is held until the transaction ends, so concurrent first-cart requests cannot both insert.
     * Pass userId for a signed-in customer, otherwise guestHash and expiresAt.
     */
    public void insertOrLockActive(Long userId, byte[] guestHash, LocalDateTime expiresAt, LocalDateTime now) {
        jdbc.update("INSERT INTO carts(user_id,guest_token_hash,status,expires_at,created_at,updated_at) VALUES(?,?,'ACTIVE',?,?,?) ON DUPLICATE KEY UPDATE id=LAST_INSERT_ID(id)",
                userId, guestHash, expiresAt, now, now);
    }
}
