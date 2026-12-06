package com.drip.store.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@Entity
@Table(name = "orders", indexes = {
        @Index(name = "idx_orders_token", columnList = "publicToken", unique = true),
        @Index(name = "idx_orders_checkout", columnList = "mpesaCheckoutRequestId"),
        @Index(name = "idx_orders_user", columnList = "userEmail")
})
public class Order {

    public static final String PENDING = "PENDING";
    public static final String CONFIRMED = "CONFIRMED";
    public static final String PROCESSING = "PROCESSING";
    public static final String SHIPPED = "SHIPPED";
    public static final String DELIVERED = "DELIVERED";
    public static final String CANCELLED = "CANCELLED";
    public static final List<String> STATUSES = List.of(PENDING, CONFIRMED, PROCESSING, SHIPPED, DELIVERED, CANCELLED);

    public static final String PAY_MPESA = "MPESA";
    public static final String PAY_COD = "COD";

    public static final String UNPAID = "UNPAID";
    public static final String PAYMENT_PENDING = "PENDING";
    public static final String PAID = "PAID";
    public static final String PAYMENT_FAILED = "FAILED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Human-friendly reference such as DRP-10042, shown to the customer. */
    @Column(unique = true)
    private String orderNumber;

    /** Unguessable key that lets a guest open their own order page. */
    @Column(nullable = false, length = 40)
    private String publicToken;

    /** Set when the customer was signed in at checkout. */
    private String userEmail;

    private String customerName;
    private String email;
    private String phone;

    private String county;
    private String town;
    @Column(length = 500)
    private String address;
    @Column(columnDefinition = "TEXT")
    private String notes;

    private String deliveryMethod;
    private String deliveryLabel;
    private double deliveryFee;
    private double subtotal;
    private double total;

    private String paymentMethod;
    private String paymentStatus;
    private String paymentMessage;
    private String mpesaPhone;
    private String mpesaCheckoutRequestId;
    private String mpesaReceipt;
    private LocalDateTime paidAt;

    private String status;
    private boolean stockReleased;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("id")
    private List<OrderItem> items = new ArrayList<>();

    @PrePersist
    void onCreate() {
        createdAt = updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public void addItem(OrderItem item) {
        item.setOrder(this);
        items.add(item);
    }
}
