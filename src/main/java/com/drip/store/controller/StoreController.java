package com.drip.store.controller;

import com.drip.store.config.StoreProperties;
import com.drip.store.service.DeliveryService;
import com.drip.store.service.EmailService;
import com.drip.store.service.MpesaService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
public class StoreController {

    private final StoreProperties store;
    private final DeliveryService delivery;
    private final MpesaService mpesa;

    private final EmailService emails;

    public StoreController(StoreProperties store, DeliveryService delivery, MpesaService mpesa, EmailService emails) {
        this.store = store;
        this.delivery = delivery;
        this.mpesa = mpesa;
        this.emails = emails;
    }

    @GetMapping({"/", "/api/health"})
    public Map<String, String> health() {
        return Map.of("status", "ok");
    }

    /** Settings the storefront needs: delivery options, payment methods and contact details. */
    @GetMapping("/api/store/config")
    public Map<String, Object> config() {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("name", store.name());
        c.put("currency", "KES");
        c.put("deliveryOptions", delivery.options());
        c.put("freeDeliveryOver", store.delivery().freeOver());
        c.put("mpesaEnabled", mpesa.isEnabled());
        c.put("codEnabled", store.codEnabled());
        c.put("emailEnabled", emails.isEnabled());
        c.put("phone", blankToNull(store.phone()));
        c.put("whatsapp", blankToNull(store.whatsapp()));
        c.put("email", blankToNull(store.email()));
        c.put("pickupLocation", store.pickupLocation());
        return c;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
