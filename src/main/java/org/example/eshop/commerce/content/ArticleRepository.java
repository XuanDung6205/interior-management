package org.example.eshop.commerce.content;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** SQL for articles. likePattern uses '=' as the LIKE escape character. */
@Repository
public class ArticleRepository {
    private static final String SUMMARY_SELECT = """
            SELECT a.id, a.title, a.slug, a.summary, a.cover_image_url, a.status,
                   COALESCE(u.full_name, u.username) AS author_name, a.published_at, a.updated_at
            FROM articles a
            JOIN users u ON u.id = a.author_id
            """;
    private static final String DETAIL_SELECT = """
            SELECT a.id, a.title, a.slug, a.summary, a.content, a.cover_image_url, a.status,
                   a.seo_title, a.seo_description, COALESCE(u.full_name, u.username) AS author_name,
                   a.published_at, a.updated_at
            FROM articles a
            JOIN users u ON u.id = a.author_id
            """;

    private final JdbcTemplate jdbc;

    public ArticleRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ---- Public pages: only published articles whose publish time has arrived

    public long countPublished(LocalDateTime now, String likePattern) {
        var args = new ArrayList<Object>();
        return count(publishedFilter(now, likePattern, args), args);
    }

    public <T> List<T> findPublished(LocalDateTime now, String likePattern, int size, long offset, RowMapper<T> mapper) {
        var args = new ArrayList<Object>();
        String where = publishedFilter(now, likePattern, args);
        args.add(size);
        args.add(offset);
        return jdbc.query(SUMMARY_SELECT + where + " ORDER BY COALESCE(a.published_at, a.created_at) DESC, a.id DESC LIMIT ? OFFSET ?", mapper, args.toArray());
    }

    public <T> List<T> findPublishedBySlug(String slug, LocalDateTime now, RowMapper<T> mapper) {
        return jdbc.query(DETAIL_SELECT + " WHERE a.slug = ? AND a.status = 'PUBLISHED' AND (a.published_at IS NULL OR a.published_at <= ?)", mapper, slug, now);
    }

    private static String publishedFilter(LocalDateTime now, String likePattern, List<Object> args) {
        StringBuilder where = new StringBuilder(" WHERE a.status = 'PUBLISHED' AND (a.published_at IS NULL OR a.published_at <= ?)");
        args.add(now);
        if (likePattern != null) {
            where.append(" AND (LOWER(a.title) LIKE ? ESCAPE '=' OR LOWER(COALESCE(a.summary, '')) LIKE ? ESCAPE '=')");
            args.add(likePattern);
            args.add(likePattern);
        }
        return where.toString();
    }

    // ---- Administration: every status

    public long countForAdmin(String likePattern, String status) {
        var args = new ArrayList<Object>();
        return count(adminFilter(likePattern, status, args), args);
    }

    public <T> List<T> findForAdmin(String likePattern, String status, int size, long offset, RowMapper<T> mapper) {
        var args = new ArrayList<Object>();
        String where = adminFilter(likePattern, status, args);
        args.add(size);
        args.add(offset);
        return jdbc.query(SUMMARY_SELECT + where + " ORDER BY a.updated_at DESC, a.id DESC LIMIT ? OFFSET ?", mapper, args.toArray());
    }

    public <T> List<T> findById(long id, RowMapper<T> mapper) {
        return jdbc.query(DETAIL_SELECT + " WHERE a.id = ?", mapper, id);
    }

    private static String adminFilter(String likePattern, String status, List<Object> args) {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (likePattern != null) {
            where.append(" AND (LOWER(a.title) LIKE ? ESCAPE '=' OR LOWER(a.slug) LIKE ? ESCAPE '=')");
            args.add(likePattern);
            args.add(likePattern);
        }
        if (status != null) {
            where.append(" AND a.status = ?");
            args.add(status);
        }
        return where.toString();
    }

    private long count(String where, List<Object> args) {
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM articles a" + where, Long.class, args.toArray());
        return total == null ? 0 : total;
    }

    // ---- Writes

    /** Returns the new id. Throws DataIntegrityViolationException when the slug is taken. */
    public long insert(long authorId, String title, String slug, String summary, String content, String coverImageUrl, String status,
                       String seoTitle, String seoDescription, LocalDateTime publishedAt, LocalDateTime now) {
        var keyHolder = new GeneratedKeyHolder();
        jdbc.update(conn -> {
            var ps = conn.prepareStatement("""
                    INSERT INTO articles(author_id, title, slug, summary, content, cover_image_url,
                                         status, seo_title, seo_description, published_at, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, authorId);
            ps.setString(2, title);
            ps.setString(3, slug);
            ps.setString(4, summary);
            ps.setString(5, content);
            ps.setString(6, coverImageUrl);
            ps.setString(7, status);
            ps.setString(8, seoTitle);
            ps.setString(9, seoDescription);
            ps.setObject(10, publishedAt);
            ps.setObject(11, now);
            ps.setObject(12, now);
            return ps;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    /** Throws DataIntegrityViolationException when the slug is taken. */
    public void update(long id, String title, String slug, String summary, String content, String coverImageUrl, String status,
                       String seoTitle, String seoDescription, LocalDateTime publishedAt, LocalDateTime now) {
        jdbc.update("""
                UPDATE articles
                SET title = ?, slug = ?, summary = ?, content = ?, cover_image_url = ?,
                    status = ?, seo_title = ?, seo_description = ?, published_at = ?, updated_at = ?
                WHERE id = ?
                """, title, slug, summary, content, coverImageUrl, status, seoTitle, seoDescription, publishedAt, now, id);
    }

    /** Returns rows deleted. */
    public int delete(long id) {
        return jdbc.update("DELETE FROM articles WHERE id = ?", id);
    }
}
