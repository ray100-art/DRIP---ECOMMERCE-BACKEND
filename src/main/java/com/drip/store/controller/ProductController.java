package com.drip.store.controller;

import com.drip.store.model.Product;
import com.drip.store.repository.ProductRepository;
import com.drip.store.web.ApiException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.concurrent.TimeUnit;

/** The public catalogue. Only active products are visible. */
@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final ProductRepository products;

    public ProductController(ProductRepository products) {
        this.products = products;
    }

    @GetMapping
    public ResponseEntity<List<Product>> list(@RequestParam(required = false) String category,
                                              @RequestParam(required = false) String q) {
        List<Product> result = products.findByActiveTrueOrderByCreatedAtDesc();
        if (category != null && !category.isBlank() && !category.equalsIgnoreCase("all")) {
            result = result.stream().filter(p -> p.getCategory().equalsIgnoreCase(category.trim())).toList();
        }
        if (q != null && !q.isBlank()) {
            String term = q.trim().toLowerCase();
            result = result.stream().filter(p -> contains(p.getName(), term) || contains(p.getBrand(), term)
                    || contains(p.getCategory(), term) || contains(p.getDescription(), term)).toList();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(60, TimeUnit.SECONDS)).body(result);
    }

    @GetMapping("/categories")
    public List<Map<String, Object>> categories() {
        Map<String, List<Product>> byCategory = new TreeMap<>();
        for (Product p : products.findByActiveTrueOrderByCreatedAtDesc()) {
            byCategory.computeIfAbsent(p.getCategory(), k -> new ArrayList<>()).add(p);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        byCategory.forEach((name, list) -> {
            String image = list.stream().filter(Product::isFeatured).map(Product::getImageUrl).filter(Objects::nonNull)
                    .findFirst().orElse(list.get(0).getImageUrl());
            out.add(Map.of("name", name, "count", list.size(), "imageUrl", image == null ? "" : image));
        });
        return out;
    }

    @GetMapping("/{id}")
    public Product get(@PathVariable Long id) {
        return products.findByIdAndActiveTrue(id).orElseThrow(() -> ApiException.notFound("This product isn't available"));
    }

    private static boolean contains(String field, String term) {
        return field != null && field.toLowerCase().contains(term);
    }
}
