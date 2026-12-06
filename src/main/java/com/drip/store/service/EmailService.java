package com.drip.store.service;

import com.drip.store.config.StoreProperties;
import com.drip.store.model.Order;
import com.drip.store.model.OrderItem;
import com.drip.store.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.text.NumberFormat;
import java.util.Locale;

/**
 * Writes the shop's emails: order received, payment received, shipped, delivered, cancelled,
 * new-order alerts for the shop owner, and password reset links. Messages are built here, while
 * the order is loaded, and handed to {@link MailOutbox} to send in the background.
 */
@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final MailOutbox outbox;
    private final StoreProperties store;
    private final String smtpHost;
    private final String smtpUser;

    public EmailService(MailOutbox outbox, StoreProperties store,
                        @Value("${spring.mail.host:}") String smtpHost,
                        @Value("${spring.mail.username:}") String smtpUser) {
        this.outbox = outbox;
        this.store = store;
        this.smtpHost = smtpHost;
        this.smtpUser = smtpUser;
    }

    /** True when an SMTP server and a sender address are configured. */
    public boolean isEnabled() {
        return !blank(smtpHost) && from() != null;
    }

    private String from() {
        String address = !blank(store.mailFrom()) ? store.mailFrom()
                : !blank(store.email()) ? store.email()
                : smtpUser;
        if (blank(address)) return null;
        return address.contains("<") ? address : store.name() + " <" + address.trim() + ">";
    }

    // ── Customer emails ────────────────────────────────────────────────────

    public void orderPlaced(Order o) {
        String next = Order.PAY_COD.equals(o.getPaymentMethod())
                ? "You'll pay " + kes(o.getTotal()) + " when your order is handed over."
                : "If you haven't completed the M-Pesa payment yet, open your order and tap Pay with M-Pesa. "
                  + "Unpaid orders are cancelled after " + hours(store.unpaidOrderMinutes()) + ".";
        toCustomer(o, "We've received your order " + o.getOrderNumber(),
                "Thank you for shopping with " + store.name() + ", " + firstName(o) + "!",
                "We've received your order and will let you know when it's on its way. " + next,
                true);
        toOwner(o, "New order " + o.getOrderNumber() + " – " + kes(o.getTotal()),
                (Order.PAY_COD.equals(o.getPaymentMethod()) ? "Pay on delivery" : "M-Pesa (awaiting payment)"));
    }

    public void paymentReceived(Order o) {
        toCustomer(o, "Payment received for order " + o.getOrderNumber(),
                "Payment received. Thank you!",
                "We've received your M-Pesa payment of " + kes(o.getTotal())
                        + (blank(o.getMpesaReceipt()) ? "" : " (receipt " + o.getMpesaReceipt() + ")")
                        + ". We're now preparing your order.",
                true);
        toOwner(o, "Paid: order " + o.getOrderNumber() + " – " + kes(o.getTotal()),
                "M-Pesa paid" + (blank(o.getMpesaReceipt()) ? "" : ", receipt " + o.getMpesaReceipt()));
    }

    public void statusChanged(Order o) {
        switch (o.getStatus()) {
            case Order.SHIPPED -> toCustomer(o, "Your order " + o.getOrderNumber() + " is on its way",
                    "Your order is on its way!",
                    o.getDeliveryMethod() != null && o.getDeliveryMethod().equals("PICKUP")
                            ? "Your order is ready for collection at " + store.pickupLocation() + "."
                            : "Your order has left our shop. Please keep your phone " + phoneHint(o) + " on so the rider or courier can reach you.",
                    false);
            case Order.DELIVERED -> toCustomer(o, "Your order " + o.getOrderNumber() + " has been delivered",
                    "Delivered. Enjoy!",
                    "Your order has been delivered. If anything isn't right, reply to this email or contact us within 7 days.",
                    false);
            case Order.CANCELLED -> toCustomer(o, "Your order " + o.getOrderNumber() + " was cancelled",
                    "Your order was cancelled",
                    (blank(o.getPaymentMessage()) ? "Your order has been cancelled." : o.getPaymentMessage() + ".")
                            + " If this is a mistake, you're welcome to order again or contact us.",
                    false);
            default -> { }
        }
    }

    // ── Accounts ───────────────────────────────────────────────────────────

    public void passwordReset(User user, String code) {
        String link = store.site() + "/account.html?reset=" + code;
        String hi = "Hello " + (blank(user.getFirstName()) ? "there" : user.getFirstName()) + ",";
        String text = hi + "\n\nWe received a request to reset your " + store.name() + " password. "
                + "Open this link within 30 minutes to choose a new one:\n\n" + link
                + "\n\nIf you didn't ask for this, you can ignore this email; your password won't change.\n";
        String html = layout("Reset your password",
                "<p>" + esc(hi) + "</p><p>We received a request to reset your " + esc(store.name())
                        + " password. This link works for 30 minutes and can be used once.</p>"
                        + button(link, "Choose a new password")
                        + "<p style=\"color:#666;font-size:13px\">If you didn't ask for this, you can ignore this email. Your password won't change.</p>");
        send(user.getEmail(), "Reset your " + store.name() + " password", text, html);
    }

    // ── Building blocks ────────────────────────────────────────────────────

    private void toCustomer(Order o, String subject, String heading, String message, boolean withItems) {
        if (blank(o.getEmail())) return;
        String link = trackingLink(o);
        StringBuilder text = new StringBuilder(heading).append("\n\n").append(message).append("\n\n")
                .append("Order ").append(o.getOrderNumber()).append("\n");
        if (withItems) {
            for (OrderItem i : o.getItems()) {
                text.append("- ").append(i.getQty()).append(" x ").append(i.getName())
                        .append(variant(i).isEmpty() ? "" : " (" + variant(i) + ")")
                        .append("  ").append(kes(i.getLineTotal())).append("\n");
            }
            text.append("Delivery (").append(o.getDeliveryLabel()).append("): ").append(fee(o)).append("\n")
                    .append("Total: ").append(kes(o.getTotal())).append("\n");
        }
        text.append("\nView your order: ").append(link).append("\n");
        String html = layout(heading, "<p>" + esc(message) + "</p>"
                + (withItems ? itemsTable(o) : "<p><strong>Order " + esc(o.getOrderNumber()) + "</strong></p>")
                + button(link, "View your order"));
        send(o.getEmail(), subject, text.toString(), html);
    }

    private void toOwner(Order o, String subject, String payment) {
        if (blank(store.email())) return;
        String customer = o.getCustomerName() + ", " + phone(o) + (blank(o.getEmail()) ? "" : ", " + o.getEmail());
        String where = o.getDeliveryLabel() + (blank(o.getTown()) ? "" : " – " + o.getTown()
                + (blank(o.getAddress()) ? "" : ", " + o.getAddress()));
        StringBuilder text = new StringBuilder(subject).append("\n\nCustomer: ").append(customer)
                .append("\nDelivery: ").append(where).append("\nPayment: ").append(payment).append("\n\n");
        for (OrderItem i : o.getItems()) {
            text.append("- ").append(i.getQty()).append(" x ").append(i.getName())
                    .append(variant(i).isEmpty() ? "" : " (" + variant(i) + ")").append("\n");
        }
        text.append("\nManage orders: ").append(store.site()).append("/admin.html\n");
        String html = layout(subject,
                "<p><strong>Customer:</strong> " + esc(customer) + "<br><strong>Delivery:</strong> " + esc(where)
                        + "<br><strong>Payment:</strong> " + esc(payment)
                        + (blank(o.getNotes()) ? "" : "<br><strong>Notes:</strong> " + esc(o.getNotes())) + "</p>"
                        + itemsTable(o) + button(store.site() + "/admin.html", "Open the admin page"));
        send(store.email(), subject, text.toString(), html);
    }

    private void send(String to, String subject, String text, String html) {
        if (!isEnabled()) {
            log.debug("Email is not configured; skipped \"{}\"", subject);
            return;
        }
        outbox.send(from(), to, subject, text, html);
    }

    private String itemsTable(Order o) {
        StringBuilder rows = new StringBuilder();
        for (OrderItem i : o.getItems()) {
            rows.append("<tr><td style=\"padding:8px 0;border-bottom:1px solid #eee\">")
                    .append(i.getQty()).append(" × ").append(esc(i.getName()))
                    .append(variant(i).isEmpty() ? "" : "<br><span style=\"color:#666;font-size:13px\">" + esc(variant(i)) + "</span>")
                    .append("</td><td style=\"padding:8px 0;border-bottom:1px solid #eee;text-align:right;white-space:nowrap\">")
                    .append(kes(i.getLineTotal())).append("</td></tr>");
        }
        return "<p><strong>Order " + esc(o.getOrderNumber()) + "</strong></p>"
                + "<table role=\"presentation\" style=\"width:100%;border-collapse:collapse;font-size:15px\">" + rows
                + row("Subtotal", kes(o.getSubtotal()), false)
                + row("Delivery – " + o.getDeliveryLabel(), fee(o), false)
                + row("Total", kes(o.getTotal()), true) + "</table>";
    }

    private static String row(String label, String value, boolean bold) {
        String w = bold ? "font-weight:700;" : "color:#444;";
        return "<tr><td style=\"padding:6px 0;" + w + "\">" + esc(label) + "</td><td style=\"padding:6px 0;text-align:right;" + w + "\">"
                + esc(value) + "</td></tr>";
    }

    private String layout(String heading, String body) {
        String contact = blank(store.phone()) ? "" : " · Call or WhatsApp " + esc(store.phone());
        return "<!DOCTYPE html><html><body style=\"margin:0;background:#f4f4f4;font-family:Arial,Helvetica,sans-serif;color:#111\">"
                + "<div style=\"max-width:560px;margin:0 auto;padding:24px 16px\">"
                + "<div style=\"background:#0a0a0a;color:#fff;padding:18px 24px;font-size:24px;font-weight:700;letter-spacing:2px\">"
                + esc(store.name()) + "</div>"
                + "<div style=\"background:#fff;padding:24px;line-height:1.55\"><h1 style=\"font-size:20px;margin:0 0 12px\">"
                + esc(heading) + "</h1>" + body + "</div>"
                + "<p style=\"color:#888;font-size:12px;text-align:center;margin-top:16px\">" + esc(store.name())
                + contact + " · <a href=\"" + esc(store.site()) + "\" style=\"color:#888\">" + esc(store.site().replaceFirst("^https?://", ""))
                + "</a></p></div></body></html>";
    }

    private static String button(String href, String label) {
        return "<p style=\"margin:24px 0\"><a href=\"" + esc(href) + "\" style=\"background:#0a0a0a;color:#fff;"
                + "padding:12px 22px;text-decoration:none;font-weight:700;display:inline-block\">" + esc(label) + "</a></p>";
    }

    private String trackingLink(Order o) {
        return store.site() + "/order.html?t=" + o.getPublicToken();
    }

    private static String variant(OrderItem i) {
        return String.join(" / ", java.util.stream.Stream.of(i.getSize(), i.getColor()).filter(s -> !blank(s)).toList());
    }

    private static String fee(Order o) {
        return o.getDeliveryFee() == 0 ? "Free" : kes(o.getDeliveryFee());
    }

    private static String firstName(Order o) {
        String n = o.getCustomerName() == null ? "" : o.getCustomerName().trim();
        return n.isEmpty() ? "friend" : n.split("\\s+")[0];
    }

    private static String phone(Order o) {
        String p = o.getPhone();
        return p != null && p.startsWith("254") && p.length() == 12 ? "0" + p.substring(3) : String.valueOf(p);
    }

    private static String phoneHint(Order o) {
        return o.getPhone() == null ? "" : "(" + phone(o) + ")";
    }

    private static String hours(int minutes) {
        return minutes % 60 == 0 ? (minutes / 60) + (minutes == 60 ? " hour" : " hours") : minutes + " minutes";
    }

    static String kes(double amount) {
        return "KES " + NumberFormat.getIntegerInstance(Locale.US).format(Math.round(amount));
    }

    private static String esc(String s) {
        return s == null ? "" : HtmlUtils.htmlEscape(s);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
