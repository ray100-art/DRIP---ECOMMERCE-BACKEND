package com.drip.store.repository;

import com.drip.store.model.Product;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long> {

    List<Product> findByActiveTrueOrderByCreatedAtDesc();

    Optional<Product> findByIdAndActiveTrue(Long id);

    List<Product> findAllByOrderByCreatedAtDesc();

    long countByActiveTrueAndStockLessThanEqual(int stock);
}
