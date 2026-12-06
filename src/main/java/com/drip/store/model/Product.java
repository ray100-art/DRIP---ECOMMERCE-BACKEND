package com.drip.store.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@Getter
@Setter
@Entity
@Table(name = "products", indexes = @Index(name = "idx_products_category", columnList = "category"))
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    private String brand;

    @Column(nullable = false)
    private String category;

    @Column(columnDefinition = "TEXT")
    private String description;

    /** Selling price in KES. */
    private double price;

    /** Previous price in KES, shown struck through when the item is on sale. */
    private Double oldPrice;

    private int stock;

    /** Main photo. Either a storefront path such as /images/x.jpg or an uploaded /api/images/{id}. */
    @Column(length = 500)
    private String imageUrl;

    /** Extra photos shown on the product page. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "product_gallery", joinColumns = @JoinColumn(name = "product_id"))
    @OrderColumn(name = "position")
    @Column(name = "url", length = 500)
    private List<String> gallery = new ArrayList<>();

    /** Comma-separated sizes the shopper must choose from, e.g. "S,M,L". Empty when none. */
    private String sizes;

    /** Comma-separated colours the shopper must choose from. Empty when none. */
    private String colors;

    /** Optional label such as "New". "Sale" is shown automatically when oldPrice is set. */
    private String badge;

    private boolean featured;

    /** Hidden from the storefront when false. */
    private boolean active = true;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    @Version
    @JsonIgnore
    private Long version;

    @PrePersist
    void onCreate() {
        createdAt = updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public List<String> sizeList() {
        return split(sizes);
    }

    public List<String> colorList() {
        return split(colors);
    }

    private static List<String> split(String csv) {
        if (csv == null || csv.isBlank()) return List.of();
        return Arrays.stream(csv.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
