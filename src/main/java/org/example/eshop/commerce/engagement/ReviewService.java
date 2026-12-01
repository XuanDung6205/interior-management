package org.example.eshop.commerce.engagement;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.content.ContentValidation;
import org.example.eshop.commerce.port.CurrentActorPort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

// Nghiệp vụ đánh giá sản phẩm sau mua: xác minh đúng chủ đơn đã giao, lưu ảnh và duyệt/phản hồi từ cửa hàng
@Service
@Transactional(readOnly = true)
public class ReviewService {
    private static final Set<String> MODERATION_STATUSES = Set.of("PENDING", "APPROVED", "REJECTED", "HIDDEN");
    private static final int MAX_IMAGES = 5;

    private final ReviewRepository reviews;
    private final CurrentActorPort actors;
    private final Clock clock;

    public ReviewService(ReviewRepository reviews, CurrentActorPort actors, Clock clock) {
        this.reviews = reviews;
        this.actors = actors;
        this.clock = clock;
    }

    public record ReviewImageView(long id, String url, String altText, int sortOrder) {}

    public record ReviewView(
            long id, long orderId, long orderItemId, long productId, String productName,
            String authorName, int rating, String title, String content, String status,
            String staffReply, String repliedByName, String repliedAt, String createdAt,
            List<ReviewImageView> images) {}

    public record ProductReviewsResponse(
            long productId, double averageRating, long totalReviews,
            List<ReviewView> items, int page, int size, int totalPages) {}

    public record ReviewPage(List<ReviewView> items, int page, int size, long totalElements, int totalPages) {}

    // Các dòng sản phẩm đã giao nhưng khách chưa đánh giá để hiển thị nút viết đánh giá
    public record EligibleItemView(
            long orderId, String orderNumber, long orderItemId, long productId,
            String productName, String variantName, String imageUrl, String placedAt) {}

    public record CreateReviewRequest(
            Long orderItemId, Integer rating, String title, String content, List<String> imageUrls) {}

    public record ModerateReviewRequest(String status, String staffReply) {}

    // Lấy danh sách đánh giá đã duyệt (APPROVED) của 1 sản phẩm kèm điểm trung bình
    public ProductReviewsResponse listForProduct(long productId, int page, int size) {
        ContentValidation.checkPage(page, size, null);
        var stats = reviews.findApprovedStats(productId);
        long total = ((Number) stats.get("cnt")).longValue();
        double avg = Math.round(((Number) stats.get("avg_rating")).doubleValue() * 10.0) / 10.0;

        var rows = reviews.findApproved(productId, size, (long) page * size, ReviewService::mapRaw);

        int totalPages = (int) Math.min(Integer.MAX_VALUE, (total + size - 1) / size);
        return new ProductReviewsResponse(productId, avg, total, attachImages(rows), page, size, totalPages);
    }

    // Danh sách sản phẩm khách đã nhận hàng thành công và chưa viết đánh giá
    public List<EligibleItemView> listEligibleForCurrentUser() {
        long userId = requireUser();
        return reviews.findEligibleItems(userId, LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC), (rs, row) -> new EligibleItemView(
                rs.getLong("order_id"),
                rs.getString("order_number"),
                rs.getLong("order_item_id"),
                rs.getLong("product_id"),
                rs.getString("product_name"),
                rs.getString("variant_name"),
                rs.getString("image_url"),
                toIso(rs.getTimestamp("placed_at"))));
    }

    // Danh sách đánh giá mà user hiện tại đã gửi (thấy được cả trạng thái PENDING/APPROVED/HIDDEN)
    public List<ReviewView> listMine() {
        long userId = requireUser();
        var rows = reviews.findByUser(userId, ReviewService::mapRaw);
        return attachImages(rows);
    }

    // Khách tạo đánh giá cho 1 dòng sản phẩm đã mua và đã giao
    @Transactional
    public ReviewView create(CreateReviewRequest req) {
        long userId = requireUser();
        if (req == null) {
            throw CommerceException.badRequest("INVALID_REQUEST", "Thiếu nội dung đánh giá.");
        }

        var errors = new LinkedHashMap<String, String>();
        if (req.orderItemId() == null || req.orderItemId() <= 0) {
            errors.put("orderItemId", "Cần chọn dòng sản phẩm đã mua.");
        }
        if (req.rating() == null || req.rating() < 1 || req.rating() > 5) {
            errors.put("rating", "Số sao phải từ 1 đến 5.");
        }
        String title = ContentValidation.optionalText(req.title(), "title", 200, errors);
        String content = ContentValidation.requiredText(req.content(), "content", 3000, errors);

        var safeImages = new ArrayList<String>();
        if (req.imageUrls() != null) {
            if (req.imageUrls().size() > MAX_IMAGES) {
                errors.put("imageUrls", "Tối đa " + MAX_IMAGES + " ảnh cho mỗi đánh giá.");
            } else {
                for (int i = 0; i < req.imageUrls().size(); i++) {
                    String url = ContentValidation.validateUrl(req.imageUrls().get(i), "imageUrls[" + i + "]", false, errors);
                    if (url != null) {
                        safeImages.add(url);
                    }
                }
            }
        }
        ContentValidation.throwIfErrors(errors);

        // Kiểm tra dòng đơn có tồn tại, đúng chủ đơn và đã giao hàng hay chưa
        var items = reviews.findOrderItemForReview(req.orderItemId(), LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));

        if (items.isEmpty()) {
            throw CommerceException.notFound("Không tìm thấy dòng đơn hàng.");
        }
        ReviewRepository.OrderItemCheck item = items.get(0);
        if (!Long.valueOf(userId).equals(item.userId())) {
            throw CommerceException.forbidden("Bạn không có quyền đánh giá đơn hàng của người khác.");
        }
        if (!item.delivered()) {
            throw CommerceException.conflict("REVIEW_NOT_ELIGIBLE", "Chỉ được đánh giá sau khi sản phẩm đã giao thành công.");
        }

        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        long reviewId;
        try {
            reviewId = reviews.insertReview(userId, item, req.rating(), title, content, now);
        } catch (DataIntegrityViolationException ex) {
            // Ràng buộc uq_reviews_order_item đảm bảo mỗi dòng đơn chỉ được đánh giá 1 lần
            throw CommerceException.conflict("REVIEW_ALREADY_EXISTS", "Sản phẩm trong đơn này đã được bạn đánh giá.");
        }

        for (int i = 0; i < safeImages.size(); i++) {
            reviews.insertImage(reviewId, safeImages.get(i), title, i);
        }
        return getById(reviewId);
    }

    // Danh sách đánh giá cho nhân viên kiểm duyệt (lọc theo status và từ khóa)
    public ReviewPage listAdmin(String status, String query, int page, int size) {
        ContentValidation.checkPage(page, size, query);
        String st = ContentValidation.trimToNull(status);
        String q = ContentValidation.trimToNull(query);

        String statusFilter = st == null ? null : st.toUpperCase(Locale.ROOT);
        String like = q == null ? null : "%" + q.toLowerCase(Locale.ROOT)
                .replace("=", "==").replace("%", "=%").replace("_", "=_") + "%";
        long total = reviews.countForModeration(statusFilter, like);
        var rows = reviews.findForModeration(statusFilter, like, size, (long) page * size, ReviewService::mapRaw);

        int totalPages = (int) Math.min(Integer.MAX_VALUE, (total + size - 1) / size);
        return new ReviewPage(attachImages(rows), page, size, total, totalPages);
    }

    // Nhân viên duyệt/ẩn/từ chối đánh giá và gửi phản hồi chính thức từ cửa hàng
    @Transactional
    public ReviewView moderate(long reviewId, ModerateReviewRequest req) {
        long staffId = requireUser();
        if (req == null) {
            throw CommerceException.badRequest("INVALID_REQUEST", "Thiếu thông tin kiểm duyệt.");
        }
        ReviewView current = getById(reviewId);
        var errors = new LinkedHashMap<String, String>();

        String rawStatus = ContentValidation.trimToNull(req.status());
        String status = rawStatus == null ? current.status() : rawStatus.toUpperCase(Locale.ROOT);
        if (!MODERATION_STATUSES.contains(status)) {
            errors.put("status", "Trạng thái phải là PENDING, APPROVED, REJECTED hoặc HIDDEN.");
        }
        String reply = ContentValidation.optionalText(req.staffReply(), "staffReply", 2000, errors);
        ContentValidation.throwIfErrors(errors);

        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        // Nếu có nhập phản hồi mới thì ghi nhận người trả lời và thời điểm phản hồi
        if (reply != null) {
            reviews.updateStatusWithReply(reviewId, status, reply, staffId, now);
        } else {
            reviews.updateStatus(reviewId, status, now);
        }
        return getById(reviewId);
    }

    private ReviewView getById(long id) {
        var rows = reviews.findById(id, ReviewService::mapRaw);
        if (rows.isEmpty()) {
            throw CommerceException.notFound("Không tìm thấy đánh giá.");
        }
        return attachImages(rows).get(0);
    }

    // Tải ảnh đánh giá theo batch (IN) để không phát sinh N+1 query
    private List<ReviewView> attachImages(List<ReviewView> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        var ids = rows.stream().map(ReviewView::id).toList();
        var grouped = new LinkedHashMap<Long, List<ReviewImageView>>();
        reviews.forEachImage(ids, rs -> {
            long revId = rs.getLong("review_id");
            grouped.computeIfAbsent(revId, k -> new ArrayList<>())
                    .add(new ReviewImageView(rs.getLong("id"), rs.getString("url"),
                            rs.getString("alt_text"), rs.getInt("sort_order")));
        });

        var result = new ArrayList<ReviewView>(rows.size());
        for (var r : rows) {
            result.add(new ReviewView(
                    r.id(), r.orderId(), r.orderItemId(), r.productId(), r.productName(),
                    r.authorName(), r.rating(), r.title(), r.content(), r.status(),
                    r.staffReply(), r.repliedByName(), r.repliedAt(), r.createdAt(),
                    List.copyOf(grouped.getOrDefault(r.id(), List.of()))));
        }
        return result;
    }

    private long requireUser() {
        Long userId = actors.currentActor().userId();
        if (userId == null) {
            throw CommerceException.forbidden("Bạn cần đăng nhập để thực hiện thao tác này.");
        }
        return userId;
    }

    private static String toIso(Timestamp ts) {
        return ts == null ? null : ts.toLocalDateTime().atOffset(ZoneOffset.UTC).toString();
    }

    private static ReviewView mapRaw(ResultSet rs, int row) throws SQLException {
        return new ReviewView(
                rs.getLong("id"),
                rs.getLong("order_id"),
                rs.getLong("order_item_id"),
                rs.getLong("product_id"),
                rs.getString("product_name"),
                rs.getString("author_name"),
                rs.getInt("rating"),
                rs.getString("title"),
                rs.getString("content"),
                rs.getString("status"),
                rs.getString("staff_reply"),
                rs.getString("replied_by_name"),
                toIso(rs.getTimestamp("replied_at")),
                toIso(rs.getTimestamp("created_at")),
                List.of());
    }
}
