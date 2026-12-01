package org.example.eshop.commerce.engagement;

import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.util.List;
import java.util.Map;

// API đánh giá dành cho khách (xem đánh giá công khai theo sản phẩm và gửi đánh giá sau mua)
@RestController
public class ReviewController {
    private final ReviewService service;
    private final ReviewImageStorageService imageStorage;

    public ReviewController(ReviewService service, ReviewImageStorageService imageStorage) {
        this.service = service;
        this.imageStorage = imageStorage;
    }

    // Xem danh sách đánh giá đã duyệt của 1 sản phẩm (công khai)
    @GetMapping("/api/commerce/products/{productId}/reviews")
    public ReviewService.ProductReviewsResponse byProduct(
            @PathVariable long productId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return service.listForProduct(productId, page, size);
    }

    // Lấy danh sách dòng đơn hàng đã giao mà khách chưa đánh giá
    @GetMapping("/api/reviews/eligible")
    public List<ReviewService.EligibleItemView> eligible() {
        return service.listEligibleForCurrentUser();
    }

    // Lấy các đánh giá mà khách hiện tại đã gửi
    @GetMapping("/api/reviews/mine")
    public List<ReviewService.ReviewView> mine() {
        return service.listMine();
    }

    // Gửi đánh giá mới cho một sản phẩm đã mua
    @PostMapping("/api/reviews")
    @ResponseStatus(HttpStatus.CREATED)
    public ReviewService.ReviewView create(@RequestBody ReviewService.CreateReviewRequest req) {
        return service.create(req);
    }

    // Tải ảnh thực tế từ máy lên cho đánh giá sản phẩm (tối đa 5 ảnh)
    @PostMapping(value = "/api/reviews/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, List<String>> uploadImages(@RequestParam("files") List<MultipartFile> files) {
        return Map.of("urls", imageStorage.storeAll(files));
    }

    // Phục vụ ảnh đánh giá đã tải lên (công khai để hiển thị trên trang sản phẩm)
    @GetMapping("/api/reviews/images/{filename}")
    public ResponseEntity<Resource> serveImage(@PathVariable String filename) {
        ReviewImageStorageService.LoadedImage loaded = imageStorage.load(filename);
        return ResponseEntity.ok()
                .contentType(loaded.mediaType())
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .header("X-Content-Type-Options", "nosniff")
                .body(loaded.resource());
    }
}
