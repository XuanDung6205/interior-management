package org.example.eshop.commerce.order;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

/** Reads the customer's cart for checkout pricing. */
@Repository
public class CheckoutCartRepository {
    public record CartLine(long variantId, int quantity) {}

    private final JdbcTemplate jdbc;

    public CheckoutCartRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** True when the cart belongs to this user, is ACTIVE and has not expired at {@code now} (UTC). */
    public boolean isActiveOwnedBy(long cartId, long userId, LocalDateTime now) {
        return !jdbc.query("SELECT id FROM carts WHERE id=? AND user_id=? AND status='ACTIVE' AND (expires_at IS NULL OR expires_at>?)",
                (rs, n) -> rs.getLong(1), cartId, userId, now).isEmpty();
    }

    public List<CartLine> lines(long cartId) {
        return jdbc.query("SELECT variant_id,quantity FROM cart_items WHERE cart_id=? ORDER BY variant_id",
                (rs, n) -> new CartLine(rs.getLong(1), rs.getInt(2)), cartId);
    }
}
