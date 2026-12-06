package com.drip.store.service;

import com.drip.store.config.MpesaProperties;
import com.drip.store.model.Order;
import com.drip.store.repository.OrderRepository;
import com.drip.store.web.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/** Lipa Na M-Pesa Online (STK Push) through Safaricom Daraja. */
@Service
public class MpesaService {

    private static final Logger log = LoggerFactory.getLogger(MpesaService.class);
    private static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneId.of("Africa/Nairobi"));

    private final MpesaProperties props;
    private final OrderRepository orders;
    private final OrderService orderService;
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    private String cachedToken;
    private Instant tokenExpires = Instant.EPOCH;

    public MpesaService(MpesaProperties props, OrderRepository orders, OrderService orderService) {
        this.props = props;
        this.orders = orders;
        this.orderService = orderService;
    }

    public boolean isEnabled() {
        return props.isConfigured();
    }

    /** Sends the payment prompt to the shopper's phone for the full order total. */
    public Order requestPayment(Order order, String phone) {
        if (!isEnabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "M-Pesa payments aren't switched on yet. Please choose pay on delivery or contact us.");
        }
        if (Order.PAID.equals(order.getPaymentStatus())) throw ApiException.conflict("This order is already paid");
        if (Order.CANCELLED.equals(order.getStatus())) throw ApiException.conflict("This order was cancelled");

        String msisdn = Phones.normalizeKenyan(phone == null || phone.isBlank() ? order.getPhone() : phone);
        String timestamp = TIMESTAMP.format(Instant.now());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("BusinessShortCode", props.shortcode());
        body.put("Password", password(timestamp));
        body.put("Timestamp", timestamp);
        body.put("TransactionType", props.transactionType());
        body.put("Amount", (long) Math.ceil(order.getTotal()));
        body.put("PartyA", msisdn);
        body.put("PartyB", props.receiver());
        body.put("PhoneNumber", msisdn);
        body.put("CallBackURL", props.callbackUrl());
        body.put("AccountReference", order.getOrderNumber());
        body.put("TransactionDesc", "Order " + order.getOrderNumber());

        JsonNode res = post("/mpesa/stkpush/v1/processrequest", body);
        if (!"0".equals(res.path("ResponseCode").asText())) {
            String msg = res.path("errorMessage").asText(res.path("ResponseDescription").asText("M-Pesa didn't accept the request"));
            log.warn("STK push rejected for {}: {}", order.getOrderNumber(), res);
            throw ApiException.badRequest("M-Pesa: " + msg);
        }
        order.setMpesaPhone(msisdn);
        order.setMpesaCheckoutRequestId(res.path("CheckoutRequestID").asText());
        order.setPaymentStatus(Order.PAYMENT_PENDING);
        order.setPaymentMessage("Check your phone and enter your M-Pesa PIN");
        return orders.save(order);
    }

    /** Asks Safaricom for the result of a pending prompt, in case the callback hasn't arrived. */
    public Order refreshStatus(Order order) {
        if (!isEnabled() || !Order.PAYMENT_PENDING.equals(order.getPaymentStatus())
                || order.getMpesaCheckoutRequestId() == null) {
            return order;
        }
        String timestamp = TIMESTAMP.format(Instant.now());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("BusinessShortCode", props.shortcode());
        body.put("Password", password(timestamp));
        body.put("Timestamp", timestamp);
        body.put("CheckoutRequestID", order.getMpesaCheckoutRequestId());
        try {
            JsonNode res = post("/mpesa/stkpushquery/v1/query", body);
            if (res.has("ResultCode")) {
                int code = res.path("ResultCode").asInt(-1);
                // The query result has no receipt number; the callback fills it in when it arrives.
                applyResult(order, code, res.path("ResultDesc").asText(), null, order.getTotal());
            }
            // Otherwise Safaricom is still processing; keep waiting.
        } catch (ApiException e) {
            log.debug("STK query not ready for {}: {}", order.getOrderNumber(), e.getMessage());
        }
        return orders.findById(order.getId()).orElse(order);
    }

    /** Handles Safaricom's callback after the shopper enters their PIN or cancels. */
    public void handleCallback(JsonNode root) {
        JsonNode cb = root.path("Body").path("stkCallback");
        String checkoutId = cb.path("CheckoutRequestID").asText("");
        int code = cb.path("ResultCode").asInt(-1);
        String receipt = null;
        double amount = 0;
        for (JsonNode item : cb.path("CallbackMetadata").path("Item")) {
            switch (item.path("Name").asText()) {
                case "MpesaReceiptNumber" -> receipt = item.path("Value").asText();
                case "Amount" -> amount = item.path("Value").asDouble();
                default -> { }
            }
        }
        final String finalReceipt = receipt;
        final double finalAmount = amount;
        orders.findByMpesaCheckoutRequestId(checkoutId).ifPresentOrElse(
                o -> applyResult(o, code, cb.path("ResultDesc").asText(), finalReceipt, finalAmount),
                () -> log.warn("M-Pesa callback for unknown CheckoutRequestID {}", checkoutId));
    }

    private void applyResult(Order order, int code, String desc, String receipt, double amount) {
        if (code == 0) {
            orderService.markPaid(order, receipt, amount);
            if (receipt != null && order.getMpesaReceipt() == null) {
                order.setMpesaReceipt(receipt);
                orders.save(order);
            }
        } else if (!Order.PAID.equals(order.getPaymentStatus())) {
            order.setPaymentStatus(Order.PAYMENT_FAILED);
            order.setPaymentMessage(friendly(code, desc));
            orders.save(order);
        }
    }

    private static String friendly(int code, String desc) {
        return switch (code) {
            case 1032 -> "You cancelled the M-Pesa prompt";
            case 1037 -> "The M-Pesa prompt timed out. Please try again with your phone unlocked.";
            case 1 -> "Your M-Pesa balance is too low for this payment";
            case 2001 -> "The M-Pesa PIN was incorrect";
            default -> desc == null || desc.isBlank() ? "The payment didn't go through" : desc;
        };
    }

    private String password(String timestamp) {
        String raw = props.shortcode() + props.passkey() + timestamp;
        return Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private synchronized String accessToken() throws IOException, InterruptedException {
        if (cachedToken != null && Instant.now().isBefore(tokenExpires)) return cachedToken;
        String basic = Base64.getEncoder().encodeToString(
                (props.consumerKey() + ":" + props.consumerSecret()).getBytes(StandardCharsets.UTF_8));
        HttpRequest req = HttpRequest.newBuilder(URI.create(props.baseUrl() + "/oauth/v1/generate?grant_type=client_credentials"))
                .header("Authorization", "Basic " + basic).timeout(Duration.ofSeconds(20)).GET().build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) throw new IOException("Daraja auth failed with HTTP " + res.statusCode());
        JsonNode json = mapper.readTree(res.body());
        cachedToken = json.path("access_token").asText();
        long seconds = json.path("expires_in").asLong(3599);
        tokenExpires = Instant.now().plusSeconds(Math.max(60, seconds - 60));
        return cachedToken;
    }

    private JsonNode post(String path, Map<String, Object> body) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(props.baseUrl() + path))
                    .header("Authorization", "Bearer " + accessToken())
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(30))
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                    .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            JsonNode json = mapper.readTree(res.body().isBlank() ? "{}" : res.body());
            if (res.statusCode() >= 400 && !json.has("ResultCode")) {
                if (res.statusCode() == 401) cachedToken = null;
                throw ApiException.badRequest(json.path("errorMessage").asText("M-Pesa is unavailable right now. Please try again."));
            }
            return json;
        } catch (IOException e) {
            log.error("Daraja request {} failed", path, e);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "We couldn't reach M-Pesa. Please try again in a moment.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(HttpStatus.BAD_GATEWAY, "We couldn't reach M-Pesa. Please try again in a moment.");
        }
    }
}
