package com.drip.store.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Safaricom Daraja settings from application.properties (the mpesa.* keys). */
@ConfigurationProperties(prefix = "mpesa")
public record MpesaProperties(
        String env,
        String consumerKey,
        String consumerSecret,
        String shortcode,
        String partyB,
        String passkey,
        String transactionType,
        String publicBaseUrl,
        String callbackSecret
) {
    public boolean isConfigured() {
        return notBlank(consumerKey) && notBlank(consumerSecret) && notBlank(passkey)
                && notBlank(shortcode) && notBlank(publicBaseUrl);
    }

    public String baseUrl() {
        return "production".equalsIgnoreCase(env) ? "https://api.safaricom.co.ke" : "https://sandbox.safaricom.co.ke";
    }

    /** Till numbers receive Buy Goods payments; for Paybill this is the shortcode itself. */
    public String receiver() {
        return notBlank(partyB) ? partyB : shortcode;
    }

    public String callbackUrl() {
        String base = publicBaseUrl.endsWith("/") ? publicBaseUrl.substring(0, publicBaseUrl.length() - 1) : publicBaseUrl;
        String secret = notBlank(callbackSecret) ? callbackSecret : "callback";
        return base + "/api/payments/mpesa/callback/" + secret;
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
