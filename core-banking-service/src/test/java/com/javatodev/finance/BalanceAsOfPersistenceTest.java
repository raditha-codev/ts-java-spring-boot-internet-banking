package com.javatodev.finance;

import com.javatodev.finance.model.TransactionType;
import com.javatodev.finance.model.dto.response.AccountBalanceAsOfResponse;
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
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
class BalanceAsOfPersistenceTest {

    private static final String ACCOUNT_A = "100015003003";
    private static final String ACCOUNT_B = "100015003004";

    private static final Instant T1 = Instant.parse("2026-01-10T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-01-15T12:00:00Z");
    private static final Instant T3 = Instant.parse("2026-01-20T15:30:00Z");

    @Autowired
    private BankAccountRepository bankAccountRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private TestRestTemplate restTemplate;

    private BigDecimal originalBalanceA;
    private BigDecimal originalBalanceB;
    private final List<Long> insertedTransactionIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        BankAccountEntity accountA = bankAccountRepository.findByNumber(ACCOUNT_A).orElseThrow();
        BankAccountEntity accountB = bankAccountRepository.findByNumber(ACCOUNT_B).orElseThrow();

        originalBalanceA = accountA.getActualBalance(); // seeded 12000.00
        originalBalanceB = accountB.getActualBalance(); // seeded 12000.00

        // Account A ledger: opening 12000.00
        // T1: -200.00 -> 11800.00
        // T2: +500.00 -> 12300.00
        // T3: -50.00  -> 12250.00 (current)
        // T3 (same timestamp, higher ID): -25.00 -> 12225.00 (current)
        saveTx(accountA, new BigDecimal("-200.00"), TransactionType.FUND_TRANSFER, "REF-A1", "TX-A1", T1);
        saveTx(accountA, new BigDecimal("500.00"), TransactionType.FUND_TRANSFER, "REF-A2", "TX-A2", T2);
        saveTx(accountA, new BigDecimal("-50.00"), TransactionType.UTILITY_PAYMENT, "REF-A3", "TX-A3", T3);
        saveTx(accountA, new BigDecimal("-25.00"), TransactionType.UTILITY_PAYMENT, "REF-A4", "TX-A4", T3);

        accountA.setActualBalance(originalBalanceA.add(new BigDecimal("225.00")));
        accountA.setAvailableBalance(accountA.getActualBalance());
        bankAccountRepository.save(accountA);

        // Account B overlapping transactions to verify cross-account isolation
        saveTx(accountB, new BigDecimal("-999.00"), TransactionType.FUND_TRANSFER, "REF-B1", "TX-B1", T2);
        saveTx(accountB, new BigDecimal("1500.00"), TransactionType.FUND_TRANSFER, "REF-B2", "TX-B2", T3);

        accountB.setActualBalance(originalBalanceB.add(new BigDecimal("501.00")));
        accountB.setAvailableBalance(accountB.getActualBalance());
        bankAccountRepository.save(accountB);
    }

    @AfterEach
    void tearDown() {
        transactionRepository.deleteAllById(insertedTransactionIds);
        insertedTransactionIds.clear();

        BankAccountEntity accountA = bankAccountRepository.findByNumber(ACCOUNT_A).orElseThrow();
        accountA.setActualBalance(originalBalanceA);
        accountA.setAvailableBalance(originalBalanceA);
        bankAccountRepository.save(accountA);

        BankAccountEntity accountB = bankAccountRepository.findByNumber(ACCOUNT_B).orElseThrow();
        accountB.setActualBalance(originalBalanceB);
        accountB.setAvailableBalance(originalBalanceB);
        bankAccountRepository.save(accountB);
    }

    private void saveTx(
        BankAccountEntity account,
        BigDecimal amount,
        TransactionType type,
        String referenceNumber,
        String transactionId,
        Instant createdAt
    ) {
        TransactionEntity saved = transactionRepository.save(TransactionEntity.builder()
            .account(account)
            .amount(amount)
            .transactionType(type)
            .referenceNumber(referenceNumber)
            .transactionId(transactionId)
            .createdAt(createdAt)
            .build());
        insertedTransactionIds.add(saved.getId());
    }

    @Test
    void balanceAsOf_inclusiveBoundary_includesTransactionAtExactTimestamp() {
        ResponseEntity<AccountBalanceAsOfResponse> response = restTemplate.getForEntity(
            "/api/v1/account/{accountNumber}/balance?asOf={asOf}",
            AccountBalanceAsOfResponse.class,
            ACCOUNT_A,
            T2.toString()
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        // T1 (-200) and T2 (+500) are included; both T3 rows (-50, -25) are reversed
        assertThat(response.getBody().getAccountNumber()).isEqualTo(ACCOUNT_A);
        assertThat(response.getBody().getAsOf()).isEqualTo(T2);
        assertThat(response.getBody().getBalanceAsOf()).isEqualByComparingTo("12300.00");
        assertThat(response.getBody().getCurrentBalance()).isEqualByComparingTo("12225.00");
        assertThat(response.getBody().getReversedTransactionCount()).isEqualTo(2);
    }

    @Test
    void balanceAsOf_justBeforeBoundary_excludesBoundaryTransaction() {
        Instant justBeforeT2 = T2.minusSeconds(1);

        ResponseEntity<AccountBalanceAsOfResponse> response = restTemplate.getForEntity(
            "/api/v1/account/{accountNumber}/balance?asOf={asOf}",
            AccountBalanceAsOfResponse.class,
            ACCOUNT_A,
            justBeforeT2.toString()
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        // Only T1 (-200) is included; T2 (+500) and both T3 rows (-50, -25) are reversed
        assertThat(response.getBody().getBalanceAsOf()).isEqualByComparingTo("11800.00");
        assertThat(response.getBody().getReversedTransactionCount()).isEqualTo(3);
    }

    @Test
    void balanceAsOf_beforeAllHistory_recoversSeededOpeningBalance() {
        Instant beforeAll = T1.minus(1, ChronoUnit.DAYS);

        ResponseEntity<AccountBalanceAsOfResponse> response = restTemplate.getForEntity(
            "/api/v1/account/{accountNumber}/balance?asOf={asOf}",
            AccountBalanceAsOfResponse.class,
            ACCOUNT_A,
            beforeAll.toString()
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getBalanceAsOf()).isEqualByComparingTo(originalBalanceA);
        assertThat(response.getBody().getReversedTransactionCount()).isEqualTo(4);
    }

    @Test
    void balanceAsOf_afterAllTransactions_returnsCurrentBalance() {
        Instant afterAll = T3.plus(1, ChronoUnit.DAYS);

        ResponseEntity<AccountBalanceAsOfResponse> response = restTemplate.getForEntity(
            "/api/v1/account/{accountNumber}/balance?asOf={asOf}",
            AccountBalanceAsOfResponse.class,
            ACCOUNT_A,
            afterAll.toString()
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getBalanceAsOf()).isEqualByComparingTo("12225.00");
        assertThat(response.getBody().getReversedTransactionCount()).isEqualTo(0);
    }

    @Test
    void balanceAsOf_unknownAccount_returnsBadRequestError() {
        ResponseEntity<String> response = restTemplate.getForEntity(
            "/api/v1/account/{accountNumber}/balance?asOf={asOf}",
            String.class,
            "999999999999",
            T2.toString()
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("1000");
    }

    @Test
    void balanceAsOf_offsetTimestamps_normalizedToUtcEquivalently() {
        // T2 is 2026-01-15T12:00:00 UTC; 2026-01-15T17:30:00+05:30 and 2026-01-15T12:00:00Z represent the same instant
        ResponseEntity<AccountBalanceAsOfResponse> utcResponse = restTemplate.getForEntity(
            "/api/v1/account/{accountNumber}/balance?asOf={asOf}",
            AccountBalanceAsOfResponse.class,
            ACCOUNT_A,
            "2026-01-15T12:00:00Z"
        );
        ResponseEntity<AccountBalanceAsOfResponse> offsetResponse = restTemplate.getForEntity(
            "/api/v1/account/{accountNumber}/balance?asOf={asOf}",
            AccountBalanceAsOfResponse.class,
            ACCOUNT_A,
            "2026-01-15T17:30:00+05:30"
        );

        assertThat(utcResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(offsetResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(utcResponse.getBody()).isNotNull();
        assertThat(offsetResponse.getBody()).isNotNull();
        assertThat(utcResponse.getBody().getAsOf()).isEqualTo(T2);
        assertThat(offsetResponse.getBody().getAsOf()).isEqualTo(T2);
        assertThat(utcResponse.getBody().getBalanceAsOf()).isEqualByComparingTo("12300.00");
        assertThat(offsetResponse.getBody().getBalanceAsOf()).isEqualByComparingTo("12300.00");
        assertThat(offsetResponse.getBody().getReversedTransactionCount()).isEqualTo(2);
    }

    @Test
    void balanceAsOf_malformedTimestamp_returnsJsonErrorWithoutReflectingInput() {
        ResponseEntity<String> response = restTemplate.getForEntity(
            "/api/v1/account/{accountNumber}/balance?asOf={asOf}",
            String.class,
            ACCOUNT_A,
            "<script>alert(1)</script>"
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("BANKING-CORE-SERVICE-1002");
        assertThat(response.getBody()).doesNotContain("<script>");
    }

    @Test
    void repositoryQuery_ordersMostRecentFirstWithIdTieBreakerAndIsolatesAccounts() {
        List<TransactionEntity> afterT1ForA =
            transactionRepository.findByAccountNumberAndCreatedAtAfterOrderByCreatedAtDescIdDesc(ACCOUNT_A, T1);

        // Should exclude T1 (inclusive boundary) and exclude all ACCOUNT_B transactions
        assertThat(afterT1ForA)
            .extracting(TransactionEntity::getTransactionId)
            .containsExactly("TX-A4", "TX-A3", "TX-A2");

        List<TransactionEntity> afterT1ForB =
            transactionRepository.findByAccountNumberAndCreatedAtAfterOrderByCreatedAtDescIdDesc(ACCOUNT_B, T1);

        assertThat(afterT1ForB)
            .extracting(TransactionEntity::getTransactionId)
            .containsExactly("TX-B2", "TX-B1");
    }
}
