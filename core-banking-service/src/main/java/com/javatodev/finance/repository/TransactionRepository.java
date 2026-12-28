package com.javatodev.finance.repository;

import com.javatodev.finance.model.TransactionType;
import com.javatodev.finance.model.entity.TransactionEntity;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface TransactionRepository extends JpaRepository<TransactionEntity, Long> {
    List<TransactionEntity> findByAccountNumberAndCreatedAtAfterOrderByCreatedAtDescIdDesc(
        String accountNumber,
        LocalDateTime asOf
    );
    @Query("""
        SELECT t FROM TransactionEntity t
        WHERE t.account.number = :accountNumber
          AND (:from IS NULL OR t.createdAt >= :from)
          AND (:to IS NULL OR t.createdAt <= :to)
          AND (:type IS NULL OR t.transactionType = :type)
        ORDER BY t.createdAt DESC, t.id DESC
        """)
    Page<TransactionEntity> findTransactionHistory(
        @Param("accountNumber") String accountNumber,
        @Param("from") LocalDateTime from,
        @Param("to") LocalDateTime to,
        @Param("type") TransactionType type,
        Pageable pageable
    );
    List<TransactionEntity> findByAccountNumberAndCreatedAtBetweenOrderByCreatedAtDesc(
        String accountNumber,
        LocalDateTime from,
        LocalDateTime to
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
