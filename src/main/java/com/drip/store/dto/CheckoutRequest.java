package com.drip.store.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.util.List;

/**
 * What the storefront sends at checkout. Prices are deliberately absent: the server looks them
 * up so a shopper can't change what they pay.
 */
public record CheckoutRequest(
        @NotBlank(message = "Please enter your full name") @Size(max = 120) String customerName,
        @Email(message = "Please enter a valid email address") @Size(max = 160) String email,
        @NotBlank(message = "Please enter your phone number") String phone,
        @NotBlank(message = "Please choose a delivery option") String deliveryMethod,
        @Size(max = 80) String county,
        @Size(max = 80) String town,
        @Size(max = 500) String address,
        @Size(max = 1000) String notes,
        @NotBlank(message = "Please choose how you'll pay") String paymentMethod,
        @NotEmpty(message = "Your bag is empty") @Size(max = 50) List<@Valid Line> items
) {
    public record Line(
            @NotNull Long productId,
            @Min(value = 1, message = "Quantity must be at least 1") @Max(value = 20, message = "You can order up to 20 of one item") int qty,
            String size,
            String color
    ) {}
}
