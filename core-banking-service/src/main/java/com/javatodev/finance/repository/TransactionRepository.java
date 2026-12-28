package com.javatodev.finance.repository;

import com.javatodev.finance.model.entity.TransactionEntity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface TransactionRepository extends JpaRepository<TransactionEntity, Long> {

    @Query("""
        SELECT t FROM TransactionEntity t
        WHERE t.account.number = :accountNumber
          AND (:from IS NULL OR t.createdAt >= :from)
          AND (:to IS NULL OR t.createdAt <= :to)
        ORDER BY t.createdAt DESC, t.id DESC
        """)
    List<TransactionEntity> findStatementTransactions(
        @Param("accountNumber") String accountNumber,
        @Param("from") Instant from,
        @Param("to") Instant to
    );

}
