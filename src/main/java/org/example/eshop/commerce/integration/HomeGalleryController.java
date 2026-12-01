package org.example.eshop.commerce.integration;

import org.example.eshop.commerce.integration.HomeGalleryService.GalleryResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HomeGalleryController {
    private final HomeGalleryService gallery;

    public HomeGalleryController(HomeGalleryService gallery) {
        this.gallery = gallery;
    }

    @GetMapping("/api/commerce/home/gallery")
    public GalleryResponse gallery() {
        return gallery.gallery();
    }
}
