package com.javatodev.finance.repository;

import com.javatodev.finance.model.entity.TransactionEntity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface TransactionRepository extends JpaRepository<TransactionEntity, Long> {

    List<TransactionEntity> findByAccountNumberAndCreatedAtBetweenOrderByCreatedAtDesc(
        String accountNumber, LocalDateTime from, LocalDateTime to
    );

    @Query("""
        SELECT t FROM TransactionEntity t
        WHERE t.account.number = :accountNumber
          AND (:from IS NULL OR t.createdAt >= :from)
          AND (:to IS NULL OR t.createdAt <= :to)
        ORDER BY t.createdAt DESC, t.id DESC
        """)
    List<TransactionEntity> findStatementTransactions(
        @Param("accountNumber") String accountNumber,
        @Param("from") LocalDateTime from,
        @Param("to") LocalDateTime to
    );

}
