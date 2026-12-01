package org.example.eshop.commerce.catalog;

import org.example.eshop.commerce.catalog.PublicCatalogResponses.*;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/catalog")
public class PublicCatalogController {
    private final PublicCatalogService catalog;

    public PublicCatalogController(PublicCatalogService catalog) {
        this.catalog = catalog;
    }

    /** The room parameter is accepted for older clients and ignored. */
    @GetMapping("/categories")
    public List<Category> categories(@RequestParam(defaultValue = "") String room) {
        return catalog.categories();
    }

    @GetMapping("/facets")
    public Facets facets() {
        return catalog.facets();
    }

    @GetMapping("/products")
    public CatalogPage products(@RequestParam Map<String,String> filters) {
        return catalog.products(filters);
    }

    @GetMapping("/products/{slug}")
    public ProductDetail product(@PathVariable String slug) {
        return catalog.product(slug);
    }
}
