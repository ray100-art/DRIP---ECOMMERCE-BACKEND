package com.drip.store.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * A product photo uploaded from the admin page. Photos live in the database so they survive
 * redeploys on hosts with a temporary disk (such as Render's free tier).
 */
@Getter
@Setter
@Entity
@Table(name = "product_images")
public class ProductImage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String contentType;

    @Lob
    @Basic(fetch = FetchType.LAZY)
    @Column(nullable = false, length = 20_000_000)
    private byte[] data;

    private LocalDateTime createdAt = LocalDateTime.now();
}
