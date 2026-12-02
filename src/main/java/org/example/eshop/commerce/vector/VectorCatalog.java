package org.example.eshop.commerce.vector;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** A deliberately narrow allowlist; prices, orders, customers and tracking never enter a document. */
@Repository
class VectorCatalog {
    record Document(long productId, String text, String fingerprint) {}
    private final JdbcTemplate jdbc;
    VectorCatalog(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    List<Long> ids(long afterId, int limit) {
        return jdbc.queryForList("SELECT id FROM products WHERE id>? ORDER BY id LIMIT ?", Long.class, afterId, limit);
    }

    Document load(long id, boolean lock) {
        var products = jdbc.query("""
                SELECT p.name,LEFT(p.description,12000) AS description
                FROM products p WHERE p.id=?
                """ + (lock ? " FOR UPDATE" : ""), (rs, n) -> Map.of(
                "name", Objects.toString(rs.getString("name"), ""),
                "description", Objects.toString(rs.getString("description"), "")), id);
        if (products.isEmpty()) return null;
        var row = products.get(0);
        StringBuilder text = new StringBuilder("Name: ").append(row.get("name"))
                .append("\nDescription: ").append(row.get("description"));
        String bounded = text.length() > GeminiEmbeddingClient.MAX_TEXT_CHARS ? text.substring(0, GeminiEmbeddingClient.MAX_TEXT_CHARS) : text.toString();
        return new Document(id, bounded, fingerprint(VectorSettings.MODEL + "\n" + bounded));
    }

    static String fingerprint(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
