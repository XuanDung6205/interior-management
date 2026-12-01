package org.example.eshop.commerce.engagement;

import org.example.eshop.commerce.common.CommerceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReviewImageStorageServiceTest {
    private static final byte[] TINY_PNG = new byte[] {
        (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13
    };
    private static final byte[] TINY_JPG = new byte[] {
        (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F', 0, 1
    };

    @Test
    void storesAndLoadsValidImages(@TempDir Path tempDir) {
        var service = new ReviewImageStorageService(tempDir.toString());
        var png = new MockMultipartFile("files", "photo.png", "image/png", TINY_PNG);
        var jpg = new MockMultipartFile("files", "chair.jpg", "image/jpeg", TINY_JPG);

        List<String> urls = service.storeAll(List.of(png, jpg));
        assertEquals(2, urls.size());
        assertTrue(urls.get(0).matches("^/api/reviews/images/[a-f0-9-]{36}\\.png$"));
        assertTrue(urls.get(1).matches("^/api/reviews/images/[a-f0-9-]{36}\\.jpg$"));

        String pngName = urls.get(0).substring("/api/reviews/images/".length());
        var loaded = service.load(pngName);
        assertEquals(MediaType.IMAGE_PNG, loaded.mediaType());
        assertTrue(loaded.resource().exists());
    }

    @Test
    void rejectsNonImageBytesEvenWithImageFilename(@TempDir Path tempDir) {
        var service = new ReviewImageStorageService(tempDir.toString());
        var fake = new MockMultipartFile("files", "evil.png", "image/png", "not-a-real-image-file".getBytes());

        assertThrows(CommerceException.class, () -> service.storeAll(List.of(fake)));
    }

    @Test
    void rejectsMoreThanFiveImages(@TempDir Path tempDir) {
        var service = new ReviewImageStorageService(tempDir.toString());
        var six = List.<org.springframework.web.multipart.MultipartFile>of(
                new MockMultipartFile("files", "1.png", "image/png", TINY_PNG),
                new MockMultipartFile("files", "2.png", "image/png", TINY_PNG),
                new MockMultipartFile("files", "3.png", "image/png", TINY_PNG),
                new MockMultipartFile("files", "4.png", "image/png", TINY_PNG),
                new MockMultipartFile("files", "5.png", "image/png", TINY_PNG),
                new MockMultipartFile("files", "6.png", "image/png", TINY_PNG)
        );
        assertThrows(CommerceException.class, () -> service.storeAll(six));
    }

    @Test
    void rejectsPathTraversalOnLoad(@TempDir Path tempDir) {
        var service = new ReviewImageStorageService(tempDir.toString());
        assertThrows(CommerceException.class, () -> service.load("../secret.png"));
        assertThrows(CommerceException.class, () -> service.load("missing.png"));
    }
}
