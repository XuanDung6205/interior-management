package org.example.eshop.commerce.ai;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * SQL for the furniture chat: conversations owned by a user or a guest, their messages,
 * and the live catalog/stock lookup used to ground answers.
 */
@Repository
public class ChatRepository {
    public record ConversationEntry(String publicId, String title, String status, Timestamp updatedAt) {}
    public record Conversation(long id, String publicId, String title, String status) {}
    public record MessageRow(long id, int sequenceNumber, String role, String content, String model, String sourcesJson, Timestamp createdAt) {}

    private static final String LIVE_CATALOG_SELECT = """
            SELECT p.id AS product_id, p.slug AS product_slug, p.name AS product_name,
                   v.sku, v.name AS variant_name, c.name AS category_name, v.price,
                   v.width_mm, v.depth_mm, v.height_mm,
                   COALESCE((SELECT SUM(ib.available_quantity)
                             FROM inventory_balances ib
                             JOIN warehouses w ON w.id = ib.warehouse_id AND w.is_active = 1
                             WHERE ib.variant_id = v.id), 0) AS available_quantity,
                   (SELECT pi.url FROM product_images pi
                    WHERE pi.product_id = p.id AND (pi.variant_id = v.id OR pi.variant_id IS NULL)
                    ORDER BY CASE WHEN pi.variant_id = v.id THEN 0 ELSE 1 END, pi.sort_order ASC, pi.id ASC
                    LIMIT 1) AS image_url,
                   (SELECT GROUP_CONCAT(DISTINCT m.name ORDER BY m.name SEPARATOR ', ')
                    FROM variant_materials vm
                    JOIN materials m ON m.id = vm.material_id
                    WHERE vm.variant_id = v.id) AS materials_text,
                   (SELECT GROUP_CONCAT(DISTINCT r.name ORDER BY r.name SEPARATOR ', ')
                    FROM product_rooms pr
                    JOIN rooms r ON r.id = pr.room_id
                    WHERE pr.product_id = p.id) AS rooms_text
            FROM product_variants v
            JOIN products p ON p.id = v.product_id
            JOIN categories c ON c.id = p.category_id
            WHERE p.status = 'ACTIVE' AND v.status = 'ACTIVE'
            """;

    private final JdbcTemplate jdbc;

    public ChatRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ---- Conversations

    private static final RowMapper<ConversationEntry> ENTRY = (rs, row) -> new ConversationEntry(
            rs.getString("public_id"), rs.getString("title"), rs.getString("status"), rs.getTimestamp("updated_at"));
    private static final RowMapper<Conversation> CONVERSATION = (rs, row) -> new Conversation(
            rs.getLong("id"), rs.getString("public_id"), rs.getString("title"), rs.getString("status"));

    /** 20 most recent conversations that are not archived. */
    public List<ConversationEntry> findConversationsOfUser(long userId) {
        return jdbc.query("""
                SELECT public_id, title, status, updated_at
                FROM chat_conversations
                WHERE user_id = ? AND status <> 'ARCHIVED'
                ORDER BY updated_at DESC, id DESC
                LIMIT 20
                """, ENTRY, userId);
    }

    public List<ConversationEntry> findConversationsOfGuest(byte[] guestHash) {
        return jdbc.query("""
                SELECT public_id, title, status, updated_at
                FROM chat_conversations
                WHERE guest_token_hash = ? AND status <> 'ARCHIVED'
                ORDER BY updated_at DESC, id DESC
                LIMIT 20
                """, ENTRY, (Object) guestHash);
    }

    /** Exactly one of userId and guestHash is set (ck_chat_owner). Returns the new id. */
    public long insertConversation(String publicId, Long userId, byte[] guestHash, String title, LocalDateTime now) {
        var keyHolder = new GeneratedKeyHolder();
        jdbc.update(conn -> {
            var ps = conn.prepareStatement("""
                    INSERT INTO chat_conversations(public_id, user_id, guest_token_hash, title, status, created_at, updated_at)
                    VALUES (?, ?, ?, ?, 'OPEN', ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, publicId);
            ps.setObject(2, userId);
            ps.setBytes(3, guestHash);
            ps.setString(4, title);
            ps.setObject(5, now);
            ps.setObject(6, now);
            return ps;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    /** Always matches the owner too, so knowing a conversation id is not enough to read it. */
    public List<Conversation> findOwnedByUser(String publicId, long userId) {
        return jdbc.query("""
                SELECT id, public_id, title, status
                FROM chat_conversations
                WHERE public_id = ? AND user_id = ?
                """, CONVERSATION, publicId, userId);
    }

    public List<Conversation> findOwnedByGuest(String publicId, byte[] guestHash) {
        return jdbc.query("""
                SELECT id, public_id, title, status
                FROM chat_conversations
                WHERE public_id = ? AND guest_token_hash = ?
                """, CONVERSATION, publicId, guestHash);
    }

    // ---- Messages

    public List<MessageRow> findMessages(long conversationId) {
        return jdbc.query("""
                SELECT id, sequence_number, role, content, model, sources, created_at
                FROM chat_messages
                WHERE conversation_id = ?
                ORDER BY sequence_number ASC
                """, (rs, r) -> new MessageRow(rs.getLong("id"), rs.getInt("sequence_number"), rs.getString("role"),
                rs.getString("content"), rs.getString("model"), rs.getString("sources"), rs.getTimestamp("created_at")), conversationId);
    }

    public Integer nextSequenceNumber(long conversationId) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(sequence_number), 0) + 1 FROM chat_messages WHERE conversation_id = ?",
                Integer.class, conversationId);
    }

    /** Adds the message and moves the conversation to the top of the list. */
    public void insertMessage(long conversationId, int sequence, String role, String content, String model, String sourcesJson, LocalDateTime now) {
        jdbc.update("""
                INSERT INTO chat_messages(conversation_id, sequence_number, role, content, model, sources, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, conversationId, sequence, role, content, model, sourcesJson, now);
        jdbc.update("UPDATE chat_conversations SET updated_at = ? WHERE id = ?", now, conversationId);
    }

    // ---- Live catalog for answers

    /**
     * Up to 5 active SKUs with live stock. maxBudget (VND) is optional; semantic ids from vector search win over
     * keyword tokens. Tokens match product, SKU, category, description, material and room names.
     */
    public <T> List<T> searchCatalog(BigDecimal maxBudget, List<Long> semanticIds, List<String> tokens, RowMapper<T> mapper) {
        StringBuilder sql = new StringBuilder(LIVE_CATALOG_SELECT);
        var args = new ArrayList<Object>();
        if (maxBudget != null) {
            sql.append(" AND v.price <= ?");
            args.add(maxBudget);
        }
        if (!semanticIds.isEmpty()) {
            sql.append(" AND p.id IN (").append(String.join(",", java.util.Collections.nCopies(semanticIds.size(), "?"))).append(")");
            args.addAll(semanticIds);
        } else if (!tokens.isEmpty()) {
            sql.append(" AND (");
            for (int i = 0; i < tokens.size(); i++) {
                if (i > 0) sql.append(" OR ");
                String like = "%" + tokens.get(i).replace("=", "==").replace("%", "=%").replace("_", "=_") + "%";
                sql.append("""
                        (LOWER(p.name) LIKE ? ESCAPE '='
                         OR LOWER(v.name) LIKE ? ESCAPE '='
                         OR LOWER(c.name) LIKE ? ESCAPE '='
                         OR LOWER(COALESCE(p.short_description, '')) LIKE ? ESCAPE '='
                         OR EXISTS (SELECT 1 FROM variant_materials vm2 JOIN materials m2 ON m2.id = vm2.material_id
                                    WHERE vm2.variant_id = v.id AND LOWER(m2.name) LIKE ? ESCAPE '=')
                         OR EXISTS (SELECT 1 FROM product_rooms pr2 JOIN rooms r2 ON r2.id = pr2.room_id
                                    WHERE pr2.product_id = p.id AND LOWER(r2.name) LIKE ? ESCAPE '='))
                        """);
                for (int k = 0; k < 6; k++) args.add(like);
            }
            sql.append(")");
        }
        sql.append(" ORDER BY available_quantity DESC, v.price ASC LIMIT 5");
        return jdbc.query(sql.toString(), mapper, args.toArray());
    }

    /** Up to 4 best-stocked active SKUs within the optional budget, when nothing matched. */
    public <T> List<T> fallbackCatalog(BigDecimal maxBudget, RowMapper<T> mapper) {
        String sql = LIVE_CATALOG_SELECT + (maxBudget != null ? " AND v.price <= ?" : "") + " ORDER BY available_quantity DESC, v.price ASC LIMIT 4";
        Object[] args = maxBudget != null ? new Object[]{maxBudget} : new Object[]{};
        return jdbc.query(sql, mapper, args);
    }
}
