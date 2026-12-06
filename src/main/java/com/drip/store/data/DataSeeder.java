package com.drip.store.data;

import com.drip.store.config.StoreProperties;
import com.drip.store.model.Product;
import com.drip.store.model.User;
import com.drip.store.repository.ProductRepository;
import com.drip.store.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * On start-up: creates or promotes the admin account from ADMIN_EMAIL / ADMIN_PASSWORD, and fills an
 * empty catalogue with the sample products in seed/products.json (photos are in the storefront's
 * images/products folder). Replace the samples with your own stock from the admin page.
 */
@Component
public class DataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final ProductRepository products;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final StoreProperties store;

    public DataSeeder(ProductRepository products, UserRepository users, PasswordEncoder passwordEncoder, StoreProperties store) {
        this.products = products;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.store = store;
    }

    @Override
    public void run(String... args) throws Exception {
        ensureAdmin();
        if (store.seedSampleProducts() && products.count() == 0) seedProducts();
    }

    private void ensureAdmin() {
        String email = store.adminEmail() == null ? "" : store.adminEmail().trim().toLowerCase();
        if (email.isEmpty()) return;
        User user = users.findByEmail(email).orElse(null);
        if (user == null) {
            String password = store.adminPassword();
            if (password == null || password.length() < 8) {
                log.warn("ADMIN_EMAIL is set but ADMIN_PASSWORD is missing or shorter than 8 characters; no admin created");
                return;
            }
            user = new User();
            user.setEmail(email);
            user.setFirstName("Admin");
            user.setPassword(passwordEncoder.encode(password));
            log.info("Created admin account {}", email);
        } else if (!user.isAdmin()) {
            log.info("Promoted {} to admin", email);
        }
        user.setRole(User.ROLE_ADMIN);
        users.save(user);
    }

    private void seedProducts() throws Exception {
        List<Product> seeded = new ArrayList<>();
        try (InputStream in = new ClassPathResource("seed/products.json").getInputStream()) {
            for (JsonNode n : new ObjectMapper().readTree(in)) {
                Product p = new Product();
                p.setName(n.path("name").asText());
                p.setCategory(n.path("category").asText());
                p.setDescription(n.path("description").asText(null));
                p.setPrice(n.path("price").asDouble());
                double old = n.path("oldPrice").asDouble(0);
                p.setOldPrice(old > 0 ? old : null);
                p.setStock(n.path("stock").asInt(10));
                p.setImageUrl("/images/products/" + n.path("slug").asText() + ".jpg");
                p.setSizes(n.path("sizes").asText(""));
                p.setColors(n.path("colors").asText(""));
                p.setBadge(n.path("badge").asText(""));
                p.setFeatured(n.path("featured").asBoolean(false));
                p.setActive(true);
                seeded.add(p);
            }
        }
        products.saveAll(seeded);
        log.info("Seeded {} sample products", seeded.size());
    }
}
