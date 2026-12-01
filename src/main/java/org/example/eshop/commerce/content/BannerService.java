package org.example.eshop.commerce.content;

import org.example.eshop.commerce.cache.CommerceReadCache;
import org.example.eshop.commerce.common.CommerceException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

@Service
@Transactional(readOnly = true) // Mặc định chỉ đọc để DB không mở lock ghi không cần thiết
public class BannerService {
    private static final Duration PUBLIC_CACHE_TTL = Duration.ofMinutes(10);
    private static final TypeReference<List<BannerView>> BANNER_LIST_TYPE = new TypeReference<>() {};

    private final BannerRepository banners;
    private final Clock clock;
    private final CommerceReadCache cache;

    public BannerService(BannerRepository banners, Clock clock, CommerceReadCache cache) {
        this.banners = banners;
        this.clock = clock;
        this.cache = cache;
    }

    // Dữ liệu trả về cho cả public và admin
    public record BannerView(
            long id, String title, String subtitle, String imageUrl, String mobileImageUrl,
            String altText, String targetUrl, String placement, int sortOrder,
            boolean isActive, String startsAt, String endsAt, String updatedAt) {
    }

    // Gói kết quả phân trang chuẩn giống các module khác
    public record BannerPage(List<BannerView> items, int page, int size, long totalElements, int totalPages) {
    }

    // Dữ liệu JSON nhận từ form tạo/sửa banner của admin
    public record BannerSaveRequest(
            String title, String subtitle, String imageUrl, String mobileImageUrl,
            String altText, String targetUrl, String placement, Integer sortOrder,
            Boolean isActive, Instant startsAt, Instant endsAt) {
    }

    // Lấy danh sách banner đang bật và còn hạn hiển thị cho trang khách (có cache 10 phút)
    public List<BannerView> listPublic(String placement) {
        String target = ContentValidation.trimToNull(placement);
        String normalized = target == null ? "HOME_HERO" : target.toUpperCase(Locale.ROOT);
        return cache.getOrLoad(CommerceReadCache.BANNERS, normalized, PUBLIC_CACHE_TTL, BANNER_LIST_TYPE, () -> {
            // Quy ước dự án: cột DATETIME(6) trong MariaDB lưu theo giờ UTC
            LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
            return banners.findVisible(normalized, now, BannerService::mapRow);
        });
    }

    // Lấy danh sách banner có lọc từ khóa, vị trí và phân trang cho màn admin
    public BannerPage listAdmin(String query, String placement, int page, int size) {
        ContentValidation.checkPage(page, size, query);
        String q = ContentValidation.trimToNull(query);
        String p = ContentValidation.trimToNull(placement);

        // Escape ký tự đặc biệt của LIKE để người dùng gõ % hoặc _ không bị tìm sai
        String like = q == null ? null : "%" + q.toLowerCase(Locale.ROOT)
                    .replace("=", "==").replace("%", "=%").replace("_", "=_") + "%";
        String placementFilter = p == null ? null : p.toUpperCase(Locale.ROOT);
        long total = banners.countForAdmin(like, placementFilter);
        var items = banners.findForAdmin(like, placementFilter, size, (long) page * size, BannerService::mapRow);

        int totalPages = (int) Math.min(Integer.MAX_VALUE, (total + size - 1) / size);
        return new BannerPage(items, page, size, total, totalPages);
    }

    // Lấy chi tiết 1 banner theo id, không có thì báo 404
    public BannerView getAdmin(long id) {
        var rows = banners.findById(id, BannerService::mapRow);
        if (rows.isEmpty()) {
            throw CommerceException.notFound("Không tìm thấy banner.");
        }
        return rows.get(0);
    }

    // Tạo mới banner và trả về bản ghi vừa lưu kèm id tự tăng
    @Transactional
    public BannerView create(BannerSaveRequest req) {
        var data = validate(req);
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        long id = banners.insert(data.title, data.subtitle, data.imageUrl, data.mobileImageUrl, data.altText, data.targetUrl,
                data.placement, data.sortOrder, data.active, toUtcDateTime(req.startsAt()), toUtcDateTime(req.endsAt()), now);

        cache.evictAfterCommit(CommerceReadCache.BANNERS);
        return getAdmin(id);
    }

    // Cập nhật banner theo id
    @Transactional
    public BannerView update(long id, BannerSaveRequest req) {
        getAdmin(id); // Kiểm tra tồn tại trước để trả 404 thay vì update 0 dòng
        var data = validate(req);
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);

        banners.update(id, data.title, data.subtitle, data.imageUrl, data.mobileImageUrl, data.altText, data.targetUrl,
                data.placement, data.sortOrder, data.active, toUtcDateTime(req.startsAt()), toUtcDateTime(req.endsAt()), now);
        cache.evictAfterCommit(CommerceReadCache.BANNERS);
        return getAdmin(id);
    }

    // Xóa hẳn banner (bảng banners không có FK tham chiếu từ đơn hàng)
    @Transactional
    public void delete(long id) {
        int affected = banners.delete(id);
        if (affected == 0) {
            throw CommerceException.notFound("Không tìm thấy banner.");
        }
        cache.evictAfterCommit(CommerceReadCache.BANNERS);
    }

    // Gom toàn bộ lỗi từng field vào Map để frontend highlight đúng ô nhập sai
    private ValidatedBanner validate(BannerSaveRequest req) {
        if (req == null) {
            throw CommerceException.badRequest("INVALID_REQUEST", "Thiếu thông tin banner.");
        }
        var errors = new LinkedHashMap<String, String>();
        String title = ContentValidation.requiredText(req.title(), "title", 200, errors);
        String subtitle = ContentValidation.optionalText(req.subtitle(), "subtitle", 500, errors);
        String imageUrl = ContentValidation.validateUrl(req.imageUrl(), "imageUrl", true, errors);
        String mobileImageUrl = ContentValidation.validateUrl(req.mobileImageUrl(), "mobileImageUrl", false, errors);
        String altText = ContentValidation.optionalText(req.altText(), "altText", 255, errors);
        String targetUrl = ContentValidation.validateUrl(req.targetUrl(), "targetUrl", false, errors);
        String placement = ContentValidation.validatePlacement(req.placement(), errors);
        ContentValidation.validateDateRange(req.startsAt(), req.endsAt(), errors);

        int sortOrder = req.sortOrder() == null ? 0 : req.sortOrder();
        if (sortOrder < 0) {
            errors.put("sortOrder", "Thứ tự hiển thị không được âm.");
        }
        ContentValidation.throwIfErrors(errors);

        boolean active = req.isActive() == null || req.isActive();
        return new ValidatedBanner(title, subtitle, imageUrl, mobileImageUrl, altText, targetUrl, placement, sortOrder,
                active);
    }

    private record ValidatedBanner(
            String title, String subtitle, String imageUrl, String mobileImageUrl,
            String altText, String targetUrl, String placement, int sortOrder, boolean active) {
    }

    private static LocalDateTime toUtcDateTime(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    // Chuyển Timestamp trong DB sang chuỗi ISO-8601 có hậu tố Z để JS parse chuẩn
    // múi giờ
    private static String toIso(Timestamp ts) {
        return ts == null ? null : ts.toLocalDateTime().atOffset(ZoneOffset.UTC).toString();
    }

    // Ánh xạ 1 dòng ResultSet từ SQL sang BannerView
    private static BannerView mapRow(ResultSet rs, int row) throws SQLException {
        return new BannerView(
                rs.getLong("id"),
                rs.getString("title"),
                rs.getString("subtitle"),
                rs.getString("image_url"),
                rs.getString("mobile_image_url"),
                rs.getString("alt_text"),
                rs.getString("target_url"),
                rs.getString("placement"),
                rs.getInt("sort_order"),
                rs.getBoolean("is_active"),
                toIso(rs.getTimestamp("starts_at")),
                toIso(rs.getTimestamp("ends_at")),
                toIso(rs.getTimestamp("updated_at")));
    }
}