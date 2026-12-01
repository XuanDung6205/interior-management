package org.example.eshop.commerce.integration;

import org.example.eshop.commerce.integration.HomeGalleryService.GallerySlide;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class HomeGalleryRepository {
    private final JdbcTemplate jdbc;

    public HomeGalleryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Active home-gallery banners inside their display window, at most 12, in display order. */
    public List<GallerySlide> findVisibleSlides() {
        return jdbc.query("""
                SELECT id, title, image_url, COALESCE(NULLIF(alt_text, ''), title) AS alt_text
                FROM banners
                WHERE placement = 'HOME_GALLERY' AND is_active = TRUE
                  AND (starts_at IS NULL OR starts_at <= CURRENT_TIMESTAMP(6))
                  AND (ends_at IS NULL OR ends_at > CURRENT_TIMESTAMP(6))
                ORDER BY sort_order, id
                LIMIT 12
                """, (rs, row) -> new GallerySlide(
                rs.getLong("id"), rs.getString("title"), rs.getString("image_url"), rs.getString("alt_text")));
    }
}
