package com.javatodev.finance.repository;

import com.javatodev.finance.model.entity.TransactionEntity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface TransactionRepository extends JpaRepository<TransactionEntity, Long> {
    List<TransactionEntity> findByAccountNumberAndCreatedAtAfterOrderByCreatedAtDescIdDesc(
        String accountNumber,
        LocalDateTime asOf
    );

    List<TransactionEntity> findByAccountNumberAndCreatedAtBetweenOrderByCreatedAtDesc(
        String accountNumber,
        LocalDateTime from,
        LocalDateTime to
    );
}
