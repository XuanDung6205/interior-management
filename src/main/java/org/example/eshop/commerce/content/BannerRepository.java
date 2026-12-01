package org.example.eshop.commerce.content;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** SQL for banners. likePattern uses '=' as the LIKE escape character. Times are UTC. */
@Repository
public class BannerRepository {
    private static final String SELECT = """
            SELECT id, title, subtitle, image_url, mobile_image_url, alt_text, target_url,
                   placement, sort_order, is_active, starts_at, ends_at, updated_at
            FROM banners
            """;

    private final JdbcTemplate jdbc;

    public BannerRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Up to 20 active banners of a placement that are inside their display window. */
    public <T> List<T> findVisible(String placement, LocalDateTime now, RowMapper<T> mapper) {
        return jdbc.query(SELECT + """
                 WHERE placement = ? AND is_active = TRUE
                  AND (starts_at IS NULL OR starts_at <= ?)
                  AND (ends_at IS NULL OR ends_at > ?)
                ORDER BY sort_order ASC, id ASC
                LIMIT 20
                """, mapper, placement, now, now);
    }

    public long countForAdmin(String likePattern, String placement) {
        var args = new ArrayList<Object>();
        String where = adminFilter(likePattern, placement, args);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM banners" + where, Long.class, args.toArray());
        return total == null ? 0 : total;
    }

    public <T> List<T> findForAdmin(String likePattern, String placement, int size, long offset, RowMapper<T> mapper) {
        var args = new ArrayList<Object>();
        String where = adminFilter(likePattern, placement, args);
        args.add(size);
        args.add(offset);
        return jdbc.query(SELECT + where + " ORDER BY placement ASC, sort_order ASC, id DESC LIMIT ? OFFSET ?", mapper, args.toArray());
    }

    private static String adminFilter(String likePattern, String placement, List<Object> args) {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (likePattern != null) {
            where.append(" AND (LOWER(title) LIKE ? ESCAPE '=' OR LOWER(COALESCE(subtitle, '')) LIKE ? ESCAPE '=')");
            args.add(likePattern);
            args.add(likePattern);
        }
        if (placement != null) {
            where.append(" AND placement = ?");
            args.add(placement);
        }
        return where.toString();
    }

    public <T> List<T> findById(long id, RowMapper<T> mapper) {
        return jdbc.query(SELECT + " WHERE id = ?", mapper, id);
    }

    /** Returns the new id. */
    public long insert(String title, String subtitle, String imageUrl, String mobileImageUrl, String altText, String targetUrl,
                       String placement, int sortOrder, boolean active, LocalDateTime startsAt, LocalDateTime endsAt, LocalDateTime now) {
        var keyHolder = new GeneratedKeyHolder();
        jdbc.update(conn -> {
            var ps = conn.prepareStatement("""
                    INSERT INTO banners(title, subtitle, image_url, mobile_image_url, alt_text, target_url,
                                        placement, sort_order, is_active, starts_at, ends_at, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, title);
            ps.setString(2, subtitle);
            ps.setString(3, imageUrl);
            ps.setString(4, mobileImageUrl);
            ps.setString(5, altText);
            ps.setString(6, targetUrl);
            ps.setString(7, placement);
            ps.setInt(8, sortOrder);
            ps.setBoolean(9, active);
            ps.setObject(10, startsAt);
            ps.setObject(11, endsAt);
            ps.setObject(12, now);
            ps.setObject(13, now);
            return ps;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    public void update(long id, String title, String subtitle, String imageUrl, String mobileImageUrl, String altText, String targetUrl,
                       String placement, int sortOrder, boolean active, LocalDateTime startsAt, LocalDateTime endsAt, LocalDateTime now) {
        jdbc.update("""
                UPDATE banners
                SET title = ?, subtitle = ?, image_url = ?, mobile_image_url = ?, alt_text = ?,
                    target_url = ?, placement = ?, sort_order = ?, is_active = ?,
                    starts_at = ?, ends_at = ?, updated_at = ?
                WHERE id = ?
                """, title, subtitle, imageUrl, mobileImageUrl, altText, targetUrl, placement, sortOrder, active, startsAt, endsAt, now, id);
    }

    /** Returns rows deleted. */
    public int delete(long id) {
        return jdbc.update("DELETE FROM banners WHERE id = ?", id);
    }
}
