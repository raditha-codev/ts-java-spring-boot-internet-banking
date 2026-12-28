package com.javatodev.finance;

import com.javatodev.finance.exception.ErrorResponse;
import com.javatodev.finance.exception.GlobalErrorCode;
import com.javatodev.finance.model.TransactionType;
import com.javatodev.finance.model.dto.response.StatementSummaryResponse;
import com.javatodev.finance.model.dto.response.TransactionTypeSummary;
import com.javatodev.finance.model.entity.BankAccountEntity;
import com.javatodev.finance.model.entity.TransactionEntity;
import com.javatodev.finance.repository.BankAccountRepository;
import com.javatodev.finance.repository.TransactionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
class StatementSummaryIntegrationTest {

    @Autowired
    private BankAccountRepository bankAccountRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private BankAccountEntity primaryAccount;
    private BankAccountEntity otherAccount;

    @BeforeEach
    void setUp() {
        transactionRepository.deleteAll();
        primaryAccount = bankAccountRepository.findByNumber("100015003000").orElseThrow();
        otherAccount = bankAccountRepository.findByNumber("100015003001").orElseThrow();
    }

    @AfterEach
    void tearDown() {
        transactionRepository.deleteAll();
    }

    @Test
    void monthlySummary_aggregatesRealPersistedRowsAndEnforcesInclusiveBoundaries() {
        transactionRepository.saveAll(List.of(
            // Strictly before March 2026 -> excluded
            TransactionEntity.builder()
                .account(primaryAccount)
                .transactionType(TransactionType.FUND_TRANSFER)
                .amount(new BigDecimal("999.00"))
                .referenceNumber("BEFORE-START")
                .transactionId("tx-before")
                .createdAt(LocalDateTime.of(2026, 2, 28, 23, 59, 59, 999_999_000))
                .build(),
            // Exact start of March 2026 -> included
            TransactionEntity.builder()
                .account(primaryAccount)
                .transactionType(TransactionType.FUND_TRANSFER)
                .amount(new BigDecimal("500.00"))
                .referenceNumber("AT-START")
                .transactionId("tx-start")
                .createdAt(LocalDateTime.of(2026, 3, 1, 0, 0, 0))
                .build(),
            // Mid-month debit -> included
            TransactionEntity.builder()
                .account(primaryAccount)
                .transactionType(TransactionType.FUND_TRANSFER)
                .amount(new BigDecimal("-125.00"))
                .referenceNumber("MID-MONTH")
                .transactionId("tx-mid")
                .createdAt(LocalDateTime.of(2026, 3, 15, 12, 30, 0))
                .build(),
            // Exact end of March 2026 (microsecond precision) -> included
            TransactionEntity.builder()
                .account(primaryAccount)
                .transactionType(TransactionType.UTILITY_PAYMENT)
                .amount(new BigDecimal("-50.50"))
                .referenceNumber("AT-END")
                .transactionId("tx-end")
                .createdAt(LocalDateTime.of(2026, 3, 31, 23, 59, 59, 999_999_000))
                .build(),
            // Strictly after March 2026 -> excluded
            TransactionEntity.builder()
                .account(primaryAccount)
                .transactionType(TransactionType.UTILITY_PAYMENT)
                .amount(new BigDecimal("-777.00"))
                .referenceNumber("AFTER-END")
                .transactionId("tx-after")
                .createdAt(LocalDateTime.of(2026, 4, 1, 0, 0, 0))
                .build(),
            // Different account in same month -> excluded
            TransactionEntity.builder()
                .account(otherAccount)
                .transactionType(TransactionType.FUND_TRANSFER)
                .amount(new BigDecimal("888.00"))
                .referenceNumber("OTHER-ACCT")
                .transactionId("tx-other")
                .createdAt(LocalDateTime.of(2026, 3, 10, 10, 0, 0))
                .build()
        ));

        ResponseEntity<StatementSummaryResponse> response = restTemplate.getForEntity(
            "/api/v1/account/100015003000/statement/summary?month=2026-03",
            StatementSummaryResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        StatementSummaryResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getAccountNumber()).isEqualTo("100015003000");
        assertThat(body.getPeriodStart()).isEqualTo(LocalDateTime.of(2026, 3, 1, 0, 0, 0));
        assertThat(body.getPeriodEnd()).isEqualTo(LocalDateTime.of(2026, 3, 31, 23, 59, 59, 999_999_000));
        assertThat(body.getTotalTransactionCount()).isEqualTo(3);
        assertThat(body.getTotalCredits()).isEqualByComparingTo("500.00");
        assertThat(body.getTotalDebits()).isEqualByComparingTo("175.50");
        assertThat(body.getNetAmount()).isEqualByComparingTo("324.50");

        assertThat(body.getTotalsByType()).hasSize(2);

        TransactionTypeSummary fundTransfer = body.getTotalsByType().get(0);
        assertThat(fundTransfer.getTransactionType()).isEqualTo(TransactionType.FUND_TRANSFER);
        assertThat(fundTransfer.getTransactionCount()).isEqualTo(2);
        assertThat(fundTransfer.getTotalCredits()).isEqualByComparingTo("500.00");
        assertThat(fundTransfer.getTotalDebits()).isEqualByComparingTo("125.00");
        assertThat(fundTransfer.getNetAmount()).isEqualByComparingTo("375.00");

        TransactionTypeSummary utilityPayment = body.getTotalsByType().get(1);
        assertThat(utilityPayment.getTransactionType()).isEqualTo(TransactionType.UTILITY_PAYMENT);
        assertThat(utilityPayment.getTransactionCount()).isEqualTo(1);
        assertThat(utilityPayment.getTotalCredits()).isEqualByComparingTo("0.00");
        assertThat(utilityPayment.getTotalDebits()).isEqualByComparingTo("50.50");
        assertThat(utilityPayment.getNetAmount()).isEqualByComparingTo("-50.50");
    }

    @Test
    void explicitPeriodSummary_enforcesInclusiveFromAndToBoundaries() {
        LocalDateTime boundaryStart = LocalDateTime.of(2026, 3, 5, 9, 0, 0);
        LocalDateTime boundaryEnd = LocalDateTime.of(2026, 3, 10, 17, 0, 0);

        transactionRepository.saveAll(List.of(
            TransactionEntity.builder()
                .account(primaryAccount)
                .transactionType(TransactionType.FUND_TRANSFER)
                .amount(new BigDecimal("10.00"))
                .referenceNumber("OUT-BEFORE")
                .transactionId("tx-out-before")
                .createdAt(boundaryStart.minusSeconds(1))
                .build(),
            TransactionEntity.builder()
                .account(primaryAccount)
                .transactionType(TransactionType.FUND_TRANSFER)
                .amount(new BigDecimal("200.00"))
                .referenceNumber("IN-START")
                .transactionId("tx-in-start")
                .createdAt(boundaryStart)
                .build(),
            TransactionEntity.builder()
                .account(primaryAccount)
                .transactionType(TransactionType.UTILITY_PAYMENT)
                .amount(new BigDecimal("-40.00"))
                .referenceNumber("IN-END")
                .transactionId("tx-in-end")
                .createdAt(boundaryEnd)
                .build(),
            TransactionEntity.builder()
                .account(primaryAccount)
                .transactionType(TransactionType.UTILITY_PAYMENT)
                .amount(new BigDecimal("-30.00"))
                .referenceNumber("OUT-AFTER")
                .transactionId("tx-out-after")
                .createdAt(boundaryEnd.plusSeconds(1))
                .build()
        ));

        ResponseEntity<StatementSummaryResponse> response = restTemplate.getForEntity(
            "/api/v1/account/100015003000/statement/summary?from=2026-03-05T09:00:00&to=2026-03-10T17:00:00",
            StatementSummaryResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        StatementSummaryResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getTotalTransactionCount()).isEqualTo(2);
        assertThat(body.getTotalCredits()).isEqualByComparingTo("200.00");
        assertThat(body.getTotalDebits()).isEqualByComparingTo("40.00");
        assertThat(body.getNetAmount()).isEqualByComparingTo("160.00");
    }

    @Test
    void emptyPeriod_returnsZeroTotalsAndEmptyBreakdown() {
        ResponseEntity<StatementSummaryResponse> response = restTemplate.getForEntity(
            "/api/v1/account/100015003000/statement/summary?month=2025-01",
            StatementSummaryResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        StatementSummaryResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getTotalTransactionCount()).isZero();
        assertThat(body.getTotalCredits()).isEqualByComparingTo("0.00");
        assertThat(body.getTotalDebits()).isEqualByComparingTo("0.00");
        assertThat(body.getNetAmount()).isEqualByComparingTo("0.00");
        assertThat(body.getTotalsByType()).isEmpty();
    }

    @Test
    void unknownAccount_returnsBadRequestWithEntityNotFoundErrorCode() {
        ResponseEntity<ErrorResponse> response = restTemplate.getForEntity(
            "/api/v1/account/999999999999/statement/summary?month=2026-03",
            ErrorResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo(GlobalErrorCode.ERROR_ENTITY_NOT_FOUND);
    }

    @Test
    void invalidPeriod_returnsBadRequestWithInvalidPeriodErrorCode() {
        ResponseEntity<ErrorResponse> response = restTemplate.getForEntity(
            "/api/v1/account/100015003000/statement/summary?from=2026-04-01T00:00:00&to=2026-03-01T00:00:00",
            ErrorResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo(GlobalErrorCode.INVALID_PERIOD);
    }

    @Test
    void legacyRowsWithoutCreatedAt_areNotMisattributedToCurrentMonth() {
        jdbcTemplate.update(
            "INSERT INTO banking_core_transaction (amount, transaction_type, reference_number, transaction_id, account_id) VALUES (?, ?, ?, ?, ?)",
            new BigDecimal("1000.00"), "FUND_TRANSFER", "LEGACY-REF", "tx-legacy", primaryAccount.getId()
        );

        ResponseEntity<StatementSummaryResponse> response = restTemplate.getForEntity(
            "/api/v1/account/100015003000/statement/summary",
            StatementSummaryResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getTotalTransactionCount()).isZero();
        assertThat(response.getBody().getTotalCredits()).isEqualByComparingTo("0.00");
        assertThat(response.getBody().getTotalsByType()).isEmpty();
    }
}
