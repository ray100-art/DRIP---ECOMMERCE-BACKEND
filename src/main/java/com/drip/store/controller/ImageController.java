package com.drip.store.controller;

import com.drip.store.model.ProductImage;
import com.drip.store.repository.ProductImageRepository;
import com.drip.store.web.ApiException;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

@RestController
public class ImageController {

    private static final Set<String> ALLOWED = Set.of("image/jpeg", "image/png", "image/webp");

    private final ProductImageRepository images;

    public ImageController(ProductImageRepository images) {
        this.images = images;
    }

    /** Admin: upload a product photo. Returns the URL to save on the product. */
    @PostMapping(path = "/api/admin/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, String> upload(@RequestParam("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) throw ApiException.badRequest("Please choose a photo");
        String type = file.getContentType() == null ? "" : file.getContentType().toLowerCase();
        if (!ALLOWED.contains(type)) throw ApiException.badRequest("Photos must be JPG, PNG or WebP");
        ProductImage img = new ProductImage();
        img.setContentType(type);
        img.setData(file.getBytes());
        img = images.save(img);
        return Map.of("url", "/api/images/" + img.getId());
    }

    @GetMapping("/api/images/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> get(@PathVariable Long id) {
        ProductImage img = images.findById(id).orElseThrow(() -> ApiException.notFound("Image not found"));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(img.getContentType()))
                .cacheControl(CacheControl.maxAge(365, TimeUnit.DAYS).cachePublic().immutable())
                .body(img.getData());
    }
}
