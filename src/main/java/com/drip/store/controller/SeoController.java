package com.drip.store.controller;

import com.drip.store.config.StoreProperties;
import com.drip.store.model.Product;
import com.drip.store.repository.ProductRepository;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * The storefront's sitemap, built from the live catalogue so search engines find every product.
 * The storefront serves it at /sitemap.xml by proxying to this endpoint (see the storefront's netlify.toml).
 */
@RestController
public class SeoController {

    /** Information pages worth listing; account, bag, checkout and admin pages are left out on purpose. */
    private static final List<String> PAGES = List.of("", "shop.html", "about.html", "contact.html",
            "delivery.html", "terms.html", "privacy.html");

    private final ProductRepository products;
    private final StoreProperties store;

    public SeoController(ProductRepository products, StoreProperties store) {
        this.products = products;
        this.store = store;
    }

    @GetMapping(value = {"/sitemap.xml", "/api/seo/sitemap.xml"}, produces = MediaType.APPLICATION_XML_VALUE)
    public ResponseEntity<String> sitemap() {
        String site = store.site();
        List<Product> live = products.findByActiveTrueOrderByCreatedAtDesc();
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n");
        for (String page : PAGES) {
            url(xml, site + "/" + page, null);
        }
        Set<String> categories = new LinkedHashSet<>();
        for (Product p : live) {
            if (p.getCategory() != null) categories.add(p.getCategory());
        }
        for (String c : categories) {
            url(xml, site + "/shop.html?category=" + java.net.URLEncoder.encode(c, java.nio.charset.StandardCharsets.UTF_8), null);
        }
        for (Product p : live) {
            LocalDateTime changed = p.getUpdatedAt() != null ? p.getUpdatedAt() : p.getCreatedAt();
            url(xml, site + "/product.html?id=" + p.getId() + "&n=" + slugify(p.getName()), changed);
        }
        xml.append("</urlset>\n");
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePublic()).body(xml.toString());
    }

    private static void url(StringBuilder xml, String loc, LocalDateTime lastModified) {
        xml.append("  <url><loc>").append(HtmlUtils.htmlEscape(loc)).append("</loc>");
        if (lastModified != null) xml.append("<lastmod>").append(lastModified.toLocalDate()).append("</lastmod>");
        xml.append("</url>\n");
    }

    /** Same rule as the storefront's slugify() so sitemap links match the links on the site. */
    static String slugify(String s) {
        return (s == null ? "" : s).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
    }
}
