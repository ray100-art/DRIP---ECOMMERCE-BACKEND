package com.drip.store.service;

import com.drip.store.web.ApiException;

import java.util.regex.Pattern;

/** Kenyan mobile numbers: accepts 07xx, 01xx, +2547xx, 2547xx (and 1xx variants). */
public final class Phones {

    private static final Pattern KE_MOBILE = Pattern.compile("^254(7|1)\\d{8}$");

    private Phones() {}

    /** Returns the number as 2547XXXXXXXX, or throws a message the shopper can act on. */
    public static String normalizeKenyan(String phone) {
        String n = phone == null ? "" : phone.replaceAll("[\\s\\-().]", "");
        if (n.startsWith("+")) n = n.substring(1);
        if (n.startsWith("0")) n = "254" + n.substring(1);
        else if (n.length() == 9 && (n.startsWith("7") || n.startsWith("1"))) n = "254" + n;
        if (!KE_MOBILE.matcher(n).matches()) {
            throw ApiException.badRequest("Please enter a valid Safaricom/Kenyan mobile number, e.g. 0712 345 678");
        }
        return n;
    }
}
