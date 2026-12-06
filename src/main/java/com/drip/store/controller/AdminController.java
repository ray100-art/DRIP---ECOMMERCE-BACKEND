package com.drip.store.controller;

import com.drip.store.model.Order;
import com.drip.store.model.Product;
import com.drip.store.model.User;
import com.drip.store.repository.OrderRepository;
import com.drip.store.repository.ProductRepository;
import com.drip.store.repository.UserRepository;
import com.drip.store.service.EmailService;
import com.drip.store.service.OrderService;
import com.drip.store.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/** Shop-owner endpoints. All require ROLE_ADMIN (see SecurityConfig). */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final ProductRepository products;
    private final OrderRepository orders;
    private final UserRepository users;
    private final OrderService orderService;

    private final EmailService emails;

    public AdminController(ProductRepository products, OrderRepository orders, UserRepository users,
                           OrderService orderService, EmailService emails) {
        this.products = products;
        this.orders = orders;
        this.users = users;
        this.orderService = orderService;
        this.emails = emails;
    }

    // ── Dashboard ──────────────────────────────────────────────────────────

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("products", products.count());
        s.put("lowStock", products.countByActiveTrueAndStockLessThanEqual(3));
        s.put("ordersToday", orders.countByCreatedAtAfter(LocalDate.now().atStartOfDay()));
        s.put("pendingOrders", orders.countByStatus(Order.PENDING));
        s.put("toShip", orders.countByStatus(Order.CONFIRMED) + orders.countByStatus(Order.PROCESSING));
        s.put("revenueTotal", orders.sumPaid());
        s.put("revenue30Days", orders.sumPaidSince(LocalDateTime.now().minusDays(30)));
        s.put("customers", users.count());
        return s;
    }

    // ── Products ───────────────────────────────────────────────────────────

    @GetMapping("/products")
    public List<Product> allProducts() {
        return products.findAllByOrderByCreatedAtDesc();
    }

    @PostMapping("/products")
    public ResponseEntity<Product> create(@RequestBody Product body) {
        Product p = new Product();
        apply(p, body);
        return ResponseEntity.status(HttpStatus.CREATED).body(products.save(p));
    }

    @PutMapping("/products/{id}")
    public Product update(@PathVariable Long id, @RequestBody Product body) {
        Product p = products.findById(id).orElseThrow(() -> ApiException.notFound("Product not found"));
        apply(p, body);
        return products.save(p);
    }

    @DeleteMapping("/products/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        if (!products.existsById(id)) throw ApiException.notFound("Product not found");
        products.deleteById(id);
        return ResponseEntity.noContent().build();
    }

    private static void apply(Product p, Product in) {
        if (in.getName() == null || in.getName().isBlank()) throw ApiException.badRequest("Product name is required");
        if (in.getCategory() == null || in.getCategory().isBlank()) throw ApiException.badRequest("Category is required");
        if (in.getPrice() <= 0) throw ApiException.badRequest("Price must be more than 0");
        if (in.getStock() < 0) throw ApiException.badRequest("Stock can't be negative");
        if (in.getOldPrice() != null && in.getOldPrice() > 0 && in.getOldPrice() <= in.getPrice()) {
            throw ApiException.badRequest("The 'was' price must be higher than the selling price");
        }
        p.setName(in.getName().trim());
        p.setBrand(blankToNull(in.getBrand()));
        p.setCategory(in.getCategory().trim());
        p.setDescription(blankToNull(in.getDescription()));
        p.setPrice(in.getPrice());
        p.setOldPrice(in.getOldPrice() == null || in.getOldPrice() <= 0 ? null : in.getOldPrice());
        p.setStock(in.getStock());
        p.setImageUrl(blankToNull(in.getImageUrl()));
        p.setGallery(in.getGallery() == null ? new ArrayList<>() : new ArrayList<>(in.getGallery().stream()
                .filter(u -> u != null && !u.isBlank()).toList()));
        p.setSizes(blankToNull(in.getSizes()));
        p.setColors(blankToNull(in.getColors()));
        p.setBadge(blankToNull(in.getBadge()));
        p.setFeatured(in.isFeatured());
        p.setActive(in.isActive());
    }

    // ── Orders ─────────────────────────────────────────────────────────────

    @GetMapping("/orders")
    public List<Order> allOrders(@RequestParam(required = false) String status) {
        return status == null || status.isBlank() || status.equalsIgnoreCase("ALL")
                ? orders.findAllByOrderByCreatedAtDesc()
                : orders.findByStatusOrderByCreatedAtDesc(status.toUpperCase());
    }

    public record OrderUpdate(String status, String paymentStatus) {}

    @PutMapping("/orders/{id}")
    @Transactional
    public Order updateOrder(@PathVariable Long id, @RequestBody OrderUpdate body) {
        Order order = orders.findById(id).orElseThrow(() -> ApiException.notFound("Order not found"));
        if (body.paymentStatus() != null && !body.paymentStatus().isBlank()) {
            String ps = body.paymentStatus().toUpperCase();
            if (!List.of(Order.UNPAID, Order.PAID).contains(ps)) throw ApiException.badRequest("Unknown payment status");
            order.setPaymentStatus(ps);
            if (Order.PAID.equals(ps) && order.getPaidAt() == null) order.setPaidAt(LocalDateTime.now());
        }
        if (body.status() != null && !body.status().isBlank()) {
            String st = body.status().toUpperCase();
            if (!Order.STATUSES.contains(st)) throw ApiException.badRequest("Unknown order status");
            if (Order.CANCELLED.equals(st)) return orderService.cancel(order, "Cancelled by the shop");
            if (Order.CANCELLED.equals(order.getStatus())) throw ApiException.conflict("A cancelled order can't be reopened");
            boolean changed = !st.equals(order.getStatus());
            order.setStatus(st);
            if (changed) {
                Order saved = orders.save(order);
                emails.statusChanged(saved);   // only shipped and delivered send an email
                return saved;
            }
        }
        return orders.save(order);
    }

    // ── Customers ──────────────────────────────────────────────────────────

    @GetMapping("/customers")
    public List<User> customers() {
        return users.findAllByOrderByCreatedAtDesc();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
