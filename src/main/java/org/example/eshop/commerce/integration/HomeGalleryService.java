package org.example.eshop.commerce.integration;

import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class HomeGalleryService {
    public record GallerySlide(long id, String title, String imageUrl, String altText) {}
    public record GalleryResponse(List<GallerySlide> items) {}

    private final HomeGalleryRepository repository;

    public HomeGalleryService(HomeGalleryRepository repository) {
        this.repository = repository;
    }

    public GalleryResponse gallery() {
        return new GalleryResponse(repository.findVisibleSlides());
    }
}
