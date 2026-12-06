package com.drip.store.controller;

import com.drip.store.dto.CheckoutRequest;
import com.drip.store.model.Order;
import com.drip.store.repository.OrderRepository;
import com.drip.store.service.EmailService;
import com.drip.store.service.OrderService;
import com.drip.store.service.RateLimiter;
import com.drip.store.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;
    private final OrderRepository orders;
    private final EmailService emails;
    private final RateLimiter limiter;

    public OrderController(OrderService orderService, OrderRepository orders, EmailService emails, RateLimiter limiter) {
        this.orderService = orderService;
        this.orders = orders;
        this.emails = emails;
        this.limiter = limiter;
    }

    /** Checkout. Works for guests and signed-in shoppers. */
    @PostMapping
    public ResponseEntity<Order> place(@Valid @RequestBody CheckoutRequest body, Authentication auth, HttpServletRequest request) {
        // Orders hold stock, so stop one device from reserving the whole shop.
        limiter.hit("order:ip:" + request.getRemoteAddr(), 10, 3600,
                "You've placed a lot of orders in a short time. Please wait a while or contact us to order more.");
        String email = auth == null || auth instanceof AnonymousAuthenticationToken ? null : auth.getName();
        Order order = orderService.place(body, email);
        emails.orderPlaced(order);
        return ResponseEntity.status(HttpStatus.CREATED).body(order);
    }

    /** The signed-in shopper's orders. */
    @GetMapping("/mine")
    public List<Order> mine(Authentication auth) {
        return orders.findByUserEmailOrderByCreatedAtDesc(auth.getName());
    }

    /** An order opened from its private link (the token is only given to the person who placed it). */
    @GetMapping("/track/{token}")
    public Order track(@PathVariable String token) {
        return byToken(token);
    }

    /** Shoppers can cancel an order until it is paid or being prepared. */
    @PostMapping("/track/{token}/cancel")
    public Order cancel(@PathVariable String token) {
        Order order = byToken(token);
        if (Order.PAID.equals(order.getPaymentStatus())) {
            throw ApiException.conflict("This order is already paid. Please contact us to cancel it.");
        }
        if (!Order.PENDING.equals(order.getStatus()) && !Order.CONFIRMED.equals(order.getStatus())) {
            throw ApiException.conflict("This order is already being prepared. Please contact us.");
        }
        return orderService.cancel(order, "Cancelled by customer");
    }

    private Order byToken(String token) {
        return orders.findByPublicToken(token).orElseThrow(() -> ApiException.notFound("We couldn't find that order"));
    }
}
