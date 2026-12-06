package com.drip.store.repository;

import com.drip.store.model.Order;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

    Optional<Order> findByPublicToken(String publicToken);

    Optional<Order> findByMpesaCheckoutRequestId(String checkoutRequestId);

    List<Order> findByUserEmailOrderByCreatedAtDesc(String userEmail);

    List<Order> findAllByOrderByCreatedAtDesc();

    List<Order> findByStatusOrderByCreatedAtDesc(String status);

    List<Order> findByPaymentMethodAndPaymentStatusInAndStatusAndCreatedAtBefore(
            String paymentMethod, List<String> paymentStatuses, String status, LocalDateTime before);

    long countByStatus(String status);

    long countByCreatedAtAfter(LocalDateTime after);

    @Query("select coalesce(sum(o.total), 0) from Order o where o.paymentStatus = 'PAID'")
    double sumPaid();

    @Query("select coalesce(sum(o.total), 0) from Order o where o.paymentStatus = 'PAID' and o.paidAt >= ?1")
    double sumPaidSince(LocalDateTime since);
}
