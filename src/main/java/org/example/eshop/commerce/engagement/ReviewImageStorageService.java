package org.example.eshop.commerce.engagement;

import org.example.eshop.commerce.common.CommerceException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class ReviewImageStorageService {
    public static final int MAX_FILES = 5;
    public static final long MAX_FILE_BYTES = 5L * 1024 * 1024;
    private static final Pattern SAFE_FILENAME = Pattern.compile("^[a-f0-9-]{36}\\.(jpg|png|gif|webp)$");

    private final Path reviewsDir;

    public ReviewImageStorageService(@Value("${app.uploads.dir:uploads}") String uploadsDir) {
        this.reviewsDir = Paths.get(uploadsDir).toAbsolutePath().normalize().resolve("reviews");
    }

    public record LoadedImage(Resource resource, MediaType mediaType) {}

    public List<String> storeAll(List<MultipartFile> files) {
        if (files == null || files.isEmpty()) {
            throw CommerceException.badRequest("INVALID_IMAGE", "Vui lòng chọn ít nhất 1 ảnh để tải lên.");
        }
        if (files.size() > MAX_FILES) {
            var errors = new LinkedHashMap<String, String>();
            errors.put("imageUrls", "Tối đa " + MAX_FILES + " ảnh cho mỗi đánh giá.");
            throw CommerceException.invalid(errors);
        }

        List<DetectedImage> validated = new ArrayList<>(files.size());
        for (int i = 0; i < files.size(); i++) {
            MultipartFile file = files.get(i);
            if (file == null || file.isEmpty()) {
                throw CommerceException.badRequest("INVALID_IMAGE", "Tệp ảnh thứ " + (i + 1) + " bị trống.");
            }
            if (file.getSize() > MAX_FILE_BYTES) {
                throw CommerceException.badRequest("IMAGE_TOO_LARGE", "Mỗi ảnh đánh giá tối đa 5 MB.");
            }
            byte[] bytes;
            try {
                bytes = file.getBytes();
            } catch (IOException ex) {
                throw CommerceException.badRequest("INVALID_IMAGE", "Không đọc được tệp ảnh tải lên.");
            }
            String ext = detectExtension(bytes);
            if (ext == null) {
                throw CommerceException.badRequest("INVALID_IMAGE", "Chỉ hỗ trợ ảnh định dạng JPG, PNG, WEBP hoặc GIF.");
            }
            validated.add(new DetectedImage(bytes, ext));
        }

        try {
            Files.createDirectories(reviewsDir);
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot create review upload directory", ex);
        }

        List<String> urls = new ArrayList<>(validated.size());
        for (DetectedImage img : validated) {
            String filename = UUID.randomUUID() + "." + img.ext();
            Path target = reviewsDir.resolve(filename).normalize();
            if (!target.startsWith(reviewsDir)) {
                throw new IllegalStateException("Invalid upload path");
            }
            try {
                Files.write(target, img.bytes());
            } catch (IOException ex) {
                throw new IllegalStateException("Cannot save review image", ex);
            }
            urls.add("/api/reviews/images/" + filename);
        }
        return urls;
    }

    public LoadedImage load(String filename) {
        if (filename == null || !SAFE_FILENAME.matcher(filename).matches()) {
            throw CommerceException.notFound("Không tìm thấy ảnh đánh giá.");
        }
        Path target = reviewsDir.resolve(filename).normalize();
        if (!target.startsWith(reviewsDir) || !Files.isRegularFile(target)) {
            throw CommerceException.notFound("Không tìm thấy ảnh đánh giá.");
        }
        try {
            Resource resource = new UrlResource(target.toUri());
            if (!resource.exists() || !resource.isReadable()) {
                throw CommerceException.notFound("Không tìm thấy ảnh đánh giá.");
            }
            return new LoadedImage(resource, mediaTypeFor(filename));
        } catch (MalformedURLException ex) {
            throw CommerceException.notFound("Không tìm thấy ảnh đánh giá.");
        }
    }

    private static MediaType mediaTypeFor(String filename) {
        String lower = filename.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".png")) return MediaType.IMAGE_PNG;
        if (lower.endsWith(".gif")) return MediaType.IMAGE_GIF;
        if (lower.endsWith(".webp")) return MediaType.parseMediaType("image/webp");
        return MediaType.IMAGE_JPEG;
    }

    private static String detectExtension(byte[] b) {
        if (b == null || b.length < 12) return null;
        // JPEG: FF D8 FF
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if ((b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G'
                && b[4] == 0x0D && b[5] == 0x0A && b[6] == 0x1A && b[7] == 0x0A) {
            return "png";
        }
        // GIF: GIF87a or GIF89a
        if (b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8'
                && (b[4] == '7' || b[4] == '9') && b[5] == 'a') {
            return "gif";
        }
        // WEBP: RIFF....WEBP
        if (b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return "webp";
        }
        return null;
    }

    private record DetectedImage(byte[] bytes, String ext) {}
}
