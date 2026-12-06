package com.drip.store.controller;

import com.drip.store.config.MpesaProperties;
import com.drip.store.model.Order;
import com.drip.store.repository.OrderRepository;
import com.drip.store.service.MpesaService;
import com.drip.store.service.RateLimiter;
import com.drip.store.web.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/payments/mpesa")
public class PaymentController {

    private static final Logger log = LoggerFactory.getLogger(PaymentController.class);

    private final MpesaService mpesa;
    private final MpesaProperties props;
    private final OrderRepository orders;
    private final ObjectMapper mapper = new ObjectMapper();

    private final RateLimiter limiter;

    public PaymentController(MpesaService mpesa, MpesaProperties props, OrderRepository orders, RateLimiter limiter) {
        this.mpesa = mpesa;
        this.props = props;
        this.orders = orders;
        this.limiter = limiter;
    }

    public record PayRequest(String phone) {}

    /** Sends an M-Pesa prompt for an order. The amount always comes from the order, never the browser. */
    @PostMapping("/{token}")
    public Order pay(@PathVariable String token, @RequestBody(required = false) PayRequest body) {
        Order order = orders.findByPublicToken(token).orElseThrow(() -> ApiException.notFound("We couldn't find that order"));
        // Each prompt rings someone's phone: cap how often one order can send them.
        limiter.hit("mpesa:" + order.getId(), 5, 15 * 60,
                "Too many payment prompts for this order. Please wait 15 minutes, or contact us for help.");
        if (!Order.PAY_MPESA.equals(order.getPaymentMethod())) {
            order.setPaymentMethod(Order.PAY_MPESA);
        }
        return mpesa.requestPayment(order, body == null ? null : body.phone());
    }

    /** Polled by the order page while the shopper is entering their PIN. */
    @GetMapping("/{token}/status")
    public Order status(@PathVariable String token) {
        Order order = orders.findByPublicToken(token).orElseThrow(() -> ApiException.notFound("We couldn't find that order"));
        return mpesa.refreshStatus(order);
    }

    /** Safaricom calls this after the shopper responds to the prompt. */
    @PostMapping("/callback/{secret}")
    public Map<String, Object> callback(@PathVariable String secret, @RequestBody String raw) {
        String expected = props.callbackSecret() == null || props.callbackSecret().isBlank() ? "callback" : props.callbackSecret();
        if (!expected.equals(secret)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Not found");
        }
        try {
            JsonNode root = mapper.readTree(raw);
            log.info("M-Pesa callback: {}", root.path("Body").path("stkCallback").path("ResultDesc").asText());
            mpesa.handleCallback(root);
        } catch (Exception e) {
            log.error("Could not process M-Pesa callback", e);
        }
        return Map.of("ResultCode", 0, "ResultDesc", "Accepted");
    }
}
