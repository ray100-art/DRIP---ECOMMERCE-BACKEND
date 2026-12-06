package com.drip.store.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Arrays;
import java.util.List;

/** Shop settings from application.properties (the store.* keys). */
@ConfigurationProperties(prefix = "store")
public record StoreProperties(
        String allowedOrigins,
        String name,
        String phone,
        String whatsapp,
        String email,
        String pickupLocation,
        Delivery delivery,
        boolean codEnabled,
        int unpaidOrderMinutes,
        boolean seedSampleProducts,
        String adminEmail,
        String adminPassword,
        String siteUrl,
        String mailFrom
) {
    /** The storefront address without a trailing slash, for links in emails and the sitemap. */
    public String site() {
        String s = siteUrl == null || siteUrl.isBlank() ? "http://localhost:5500" : siteUrl.trim();
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }

    public record Delivery(double nairobiFee, double countrywideFee, double freeOver) {}

    public List<String> allowedOriginList() {
        return Arrays.stream(allowedOrigins == null ? new String[0] : allowedOrigins.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
