package com.drip.store.service;

import com.drip.store.config.StoreProperties;
import com.drip.store.dto.CheckoutRequest;
import com.drip.store.model.Order;
import com.drip.store.model.OrderItem;
import com.drip.store.model.Product;
import com.drip.store.repository.OrderRepository;
import com.drip.store.repository.ProductRepository;
import com.drip.store.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orders;
    private final ProductRepository products;
    private final DeliveryService delivery;
    private final StoreProperties store;
    private final EmailService emails;

    public OrderService(OrderRepository orders, ProductRepository products, DeliveryService delivery,
                        StoreProperties store, EmailService emails) {
        this.orders = orders;
        this.products = products;
        this.delivery = delivery;
        this.store = store;
        this.emails = emails;
    }

    /** Creates an order from the shopper's bag, pricing every line from the database and reserving stock. */
    @Transactional
    public Order place(CheckoutRequest req, String signedInEmail) {
        DeliveryService.Option option = delivery.find(req.deliveryMethod());
        String payment = req.paymentMethod().trim().toUpperCase();
        if (!payment.equals(Order.PAY_MPESA) && !payment.equals(Order.PAY_COD)) {
            throw ApiException.badRequest("Please choose how you'll pay");
        }
        if (payment.equals(Order.PAY_COD) && (!store.codEnabled() || !option.codAllowed())) {
            throw ApiException.badRequest("Pay on delivery isn't available for " + option.label().toLowerCase() + ". Please pay with M-Pesa.");
        }
        if (option.needsAddress() && (isBlank(req.town()) || isBlank(req.address()))) {
            throw ApiException.badRequest("Please enter your town and delivery address");
        }
        if (option.code().equals("COUNTRYWIDE") && isBlank(req.county())) {
            throw ApiException.badRequest("Please choose your county");
        }

        Order order = new Order();
        order.setPublicToken(UUID.randomUUID().toString().replace("-", ""));
        order.setUserEmail(signedInEmail);
        order.setCustomerName(req.customerName().trim());
        order.setEmail(isBlank(req.email()) ? signedInEmail : req.email().trim().toLowerCase());
        order.setPhone(Phones.normalizeKenyan(req.phone()));
        order.setCounty(trim(req.county()));
        order.setTown(trim(req.town()));
        order.setAddress(trim(req.address()));
        order.setNotes(trim(req.notes()));
        order.setDeliveryMethod(option.code());
        order.setDeliveryLabel(option.label());
        order.setPaymentMethod(payment);
        order.setPaymentStatus(Order.UNPAID);
        order.setStatus(Order.PENDING);

        double subtotal = 0;
        for (CheckoutRequest.Line line : req.items()) {
            Product p = products.findByIdAndActiveTrue(line.productId())
                    .orElseThrow(() -> ApiException.badRequest("An item in your bag is no longer available. Please remove it and try again."));
            String size = pickOption(p.sizeList(), line.size(), "size", p.getName());
            String color = pickOption(p.colorList(), line.color(), "colour", p.getName());
            if (p.getStock() < line.qty()) {
                throw ApiException.conflict(p.getStock() == 0
                        ? p.getName() + " just sold out. Please remove it from your bag."
                        : "Only " + p.getStock() + " left of " + p.getName() + ". Please reduce the quantity.");
            }
            p.setStock(p.getStock() - line.qty());

            OrderItem item = new OrderItem();
            item.setProductId(p.getId());
            item.setName(p.getName());
            item.setImageUrl(p.getImageUrl());
            item.setSize(size);
            item.setColor(color);
            item.setUnitPrice(p.getPrice());
            item.setQty(line.qty());
            item.setLineTotal(p.getPrice() * line.qty());
            order.addItem(item);
            subtotal += item.getLineTotal();
        }

        double fee = delivery.feeFor(option, subtotal);
        order.setSubtotal(subtotal);
        order.setDeliveryFee(fee);
        order.setTotal(subtotal + fee);

        Order saved = orders.save(order);
        saved.setOrderNumber("DRP-" + (10000 + saved.getId()));
        return saved;
    }

    /** Cancels an order and puts its items back in stock (once). */
    @Transactional
    public Order cancel(Order order, String reason) {
        if (Order.CANCELLED.equals(order.getStatus())) return order;
        order.setStatus(Order.CANCELLED);
        if (reason != null) order.setPaymentMessage(reason);
        releaseStock(order);
        Order saved = orders.save(order);
        emails.statusChanged(saved);
        return saved;
    }

    void releaseStock(Order order) {
        if (order.isStockReleased()) return;
        for (OrderItem item : order.getItems()) {
            products.findById(item.getProductId()).ifPresent(p -> p.setStock(p.getStock() + item.getQty()));
        }
        order.setStockReleased(true);
    }

    /** Marks an M-Pesa payment as received. */
    @Transactional
    public void markPaid(Order order, String receipt, double amount) {
        if (Order.PAID.equals(order.getPaymentStatus())) return;
        if (amount + 0.5 < order.getTotal()) {
            order.setPaymentStatus(Order.PAYMENT_FAILED);
            order.setPaymentMessage("Received KES " + Math.round(amount) + " but the order total is KES " + Math.round(order.getTotal()));
            log.warn("Order {} underpaid: {} < {}", order.getOrderNumber(), amount, order.getTotal());
        } else {
            order.setPaymentStatus(Order.PAID);
            order.setPaymentMessage("Payment received");
            order.setMpesaReceipt(receipt);
            order.setPaidAt(LocalDateTime.now());
            if (Order.PENDING.equals(order.getStatus())) order.setStatus(Order.CONFIRMED);
            if (Order.CANCELLED.equals(order.getStatus())) {
                // Paid after the hold expired: flag it so the shop owner can follow up.
                order.setPaymentMessage("Payment received after the order was cancelled. Please contact the customer.");
            }
        }
        orders.save(order);
        if (Order.PAID.equals(order.getPaymentStatus())) emails.paymentReceived(order);
    }

    /** Releases stock held by M-Pesa orders that were never paid. */
    @Scheduled(fixedDelay = 10 * 60 * 1000, initialDelay = 60 * 1000)
    @Transactional
    public void cancelAbandonedOrders() {
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(store.unpaidOrderMinutes());
        List<Order> stale = orders.findByPaymentMethodAndPaymentStatusInAndStatusAndCreatedAtBefore(
                Order.PAY_MPESA, List.of(Order.UNPAID, Order.PAYMENT_PENDING, Order.PAYMENT_FAILED), Order.PENDING, cutoff);
        for (Order o : stale) {
            cancel(o, "Cancelled automatically: payment was not completed");
            log.info("Cancelled unpaid order {}", o.getOrderNumber());
        }
    }

    private static String pickOption(List<String> allowed, String chosen, String label, String productName) {
        if (allowed.isEmpty()) return null;
        if (isBlank(chosen)) throw ApiException.badRequest("Please choose a " + label + " for " + productName);
        return allowed.stream().filter(a -> a.equalsIgnoreCase(chosen.trim())).findFirst()
                .orElseThrow(() -> ApiException.badRequest("That " + label + " isn't available for " + productName));
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String trim(String s) {
        return isBlank(s) ? null : s.trim();
    }
}
