package com.drip.store.service;

import com.drip.store.config.StoreProperties;
import com.drip.store.web.ApiException;
import org.springframework.stereotype.Service;

import java.util.List;

/** The delivery choices offered at checkout and their fees. */
@Service
public class DeliveryService {

    public record Option(String code, String label, String eta, double fee, boolean freeEligible,
                         boolean needsAddress, boolean codAllowed) {}

    private final StoreProperties store;

    public DeliveryService(StoreProperties store) {
        this.store = store;
    }

    public List<Option> options() {
        return List.of(
                new Option("PICKUP", "Pick up from our shop (" + store.pickupLocation() + ")", "Ready in 1 day", 0, false, false, true),
                new Option("NAIROBI", "Delivery within Nairobi", "1–2 working days", store.delivery().nairobiFee(), true, true, true),
                new Option("COUNTRYWIDE", "Countrywide courier", "2–4 working days", store.delivery().countrywideFee(), true, true, false)
        );
    }

    public Option find(String code) {
        return options().stream().filter(o -> o.code().equalsIgnoreCase(code)).findFirst()
                .orElseThrow(() -> ApiException.badRequest("Please choose a delivery option"));
    }

    public double feeFor(Option option, double subtotal) {
        double freeOver = store.delivery().freeOver();
        if (option.freeEligible() && freeOver > 0 && subtotal >= freeOver) return 0;
        return option.fee();
    }
}
