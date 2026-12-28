package com.javatodev.finance;

import com.javatodev.finance.exception.ErrorResponse;
import com.javatodev.finance.exception.GlobalErrorCode;
import com.javatodev.finance.model.TransactionType;
import com.javatodev.finance.model.dto.response.TransactionHistoryItem;
import com.javatodev.finance.model.dto.response.TransactionHistoryResponse;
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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
class TransactionHistoryIntegrationTest {

    private static final String PRIMARY_ACCOUNT = "100015003005";
    private static final String OTHER_ACCOUNT = "100015003006";
    private static final String EMPTY_ACCOUNT = "100015003007";

    @Autowired
    private BankAccountRepository bankAccountRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private TestRestTemplate restTemplate;

    private final List<Long> insertedIds = new ArrayList<>();

    private final LocalDateTime t1 = LocalDateTime.of(2026, 1, 10, 9, 0, 0);
    private final LocalDateTime t2 = LocalDateTime.of(2026, 1, 15, 12, 0, 0);
    private final LocalDateTime t3 = LocalDateTime.of(2026, 1, 20, 18, 30, 0);
    private final LocalDateTime t4 = LocalDateTime.of(2026, 1, 25, 23, 59, 59);

    @BeforeEach
    void setUp() {
        BankAccountEntity primary = bankAccountRepository.findByNumber(PRIMARY_ACCOUNT).orElseThrow();
        BankAccountEntity other = bankAccountRepository.findByNumber(OTHER_ACCOUNT).orElseThrow();

        saveTx(primary, "tx-1", TransactionType.FUND_TRANSFER, new BigDecimal("-100.00"), "REF-1", t1);
        saveTx(primary, "tx-2a", TransactionType.UTILITY_PAYMENT, new BigDecimal("-50.00"), "REF-2A", t2);
        saveTx(primary, "tx-2b", TransactionType.FUND_TRANSFER, new BigDecimal("250.00"), "REF-2B", t2);
        saveTx(primary, "tx-3", TransactionType.UTILITY_PAYMENT, new BigDecimal("-75.50"), "REF-3", t3);
        saveTx(primary, "tx-4", TransactionType.FUND_TRANSFER, new BigDecimal("-20.00"), "REF-4", t4);
        saveTx(other, "tx-other", TransactionType.FUND_TRANSFER, new BigDecimal("999.00"), "REF-OTHER", t3);
    }

    @AfterEach
    void tearDown() {
        transactionRepository.deleteAllById(insertedIds);
        insertedIds.clear();
    }

    private void saveTx(
        BankAccountEntity account,
        String txId,
        TransactionType type,
        BigDecimal amount,
        String ref,
        LocalDateTime createdAt
    ) {
        TransactionEntity saved = transactionRepository.save(TransactionEntity.builder()
            .account(account)
            .transactionId(txId)
            .transactionType(type)
            .amount(amount)
            .referenceNumber(ref)
            .createdAt(createdAt)
            .build());
        insertedIds.add(saved.getId());
    }

    @Test
    void returnsTransactionsOrderedMostRecentFirstAndIsolatedByAccount() {
        ResponseEntity<TransactionHistoryResponse> response = restTemplate.getForEntity(
            "/api/v1/account/" + PRIMARY_ACCOUNT + "/transactions",
            TransactionHistoryResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        TransactionHistoryResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getAccountNumber()).isEqualTo(PRIMARY_ACCOUNT);
        assertThat(body.getTotalElements()).isEqualTo(5);
        assertThat(body.getTotalPages()).isEqualTo(1);
        assertThat(body.getTransactions())
            .extracting(TransactionHistoryItem::getTransactionId)
            .containsExactly("tx-4", "tx-3", "tx-2b", "tx-2a", "tx-1");
    }

    @Test
    void includesExactFromAndToBoundariesAndExcludesOutsideRange() {
        String url = "/api/v1/account/" + PRIMARY_ACCOUNT + "/transactions"
            + "?from=2026-01-15T12:00:00&to=2026-01-20T18:30:00";

        ResponseEntity<TransactionHistoryResponse> response = restTemplate.getForEntity(
            url, TransactionHistoryResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getTotalElements()).isEqualTo(3);
        assertThat(response.getBody().getTransactions())
            .extracting(TransactionHistoryItem::getTransactionId)
            .containsExactly("tx-3", "tx-2b", "tx-2a");
    }

    @Test
    void supportsOpenEndedFromAndToFilters() {
        ResponseEntity<TransactionHistoryResponse> fromOnly = restTemplate.getForEntity(
            "/api/v1/account/" + PRIMARY_ACCOUNT + "/transactions?from=2026-01-20T18:30:00",
            TransactionHistoryResponse.class
        );
        assertThat(fromOnly.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fromOnly.getBody().getTransactions())
            .extracting(TransactionHistoryItem::getTransactionId)
            .containsExactly("tx-4", "tx-3");

        ResponseEntity<TransactionHistoryResponse> toOnly = restTemplate.getForEntity(
            "/api/v1/account/" + PRIMARY_ACCOUNT + "/transactions?to=2026-01-10T09:00:00",
            TransactionHistoryResponse.class
        );
        assertThat(toOnly.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(toOnly.getBody().getTransactions())
            .extracting(TransactionHistoryItem::getTransactionId)
            .containsExactly("tx-1");
    }

    @Test
    void filtersByTransactionTypeAloneAndWithDateRange() {
        ResponseEntity<TransactionHistoryResponse> utilityOnly = restTemplate.getForEntity(
            "/api/v1/account/" + PRIMARY_ACCOUNT + "/transactions?type=UTILITY_PAYMENT",
            TransactionHistoryResponse.class
        );
        assertThat(utilityOnly.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(utilityOnly.getBody().getTransactions())
            .extracting(TransactionHistoryItem::getTransactionId)
            .containsExactly("tx-3", "tx-2a");

        ResponseEntity<TransactionHistoryResponse> combined = restTemplate.getForEntity(
            "/api/v1/account/" + PRIMARY_ACCOUNT
                + "/transactions?type=FUND_TRANSFER&from=2026-01-15T12:00:00&to=2026-01-25T23:59:59",
            TransactionHistoryResponse.class
        );
        assertThat(combined.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(combined.getBody().getTransactions())
            .extracting(TransactionHistoryItem::getTransactionId)
            .containsExactly("tx-4", "tx-2b");
    }

    @Test
    void paginatesResultsDeterministically() {
        ResponseEntity<TransactionHistoryResponse> page0 = restTemplate.getForEntity(
            "/api/v1/account/" + PRIMARY_ACCOUNT + "/transactions?page=0&size=2",
            TransactionHistoryResponse.class
        );
        assertThat(page0.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(page0.getBody().getPage()).isEqualTo(0);
        assertThat(page0.getBody().getSize()).isEqualTo(2);
        assertThat(page0.getBody().getTotalElements()).isEqualTo(5);
        assertThat(page0.getBody().getTotalPages()).isEqualTo(3);
        assertThat(page0.getBody().getTransactions())
            .extracting(TransactionHistoryItem::getTransactionId)
            .containsExactly("tx-4", "tx-3");

        ResponseEntity<TransactionHistoryResponse> page2 = restTemplate.getForEntity(
            "/api/v1/account/" + PRIMARY_ACCOUNT + "/transactions?page=2&size=2",
            TransactionHistoryResponse.class
        );
        assertThat(page2.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(page2.getBody().getTransactions())
            .extracting(TransactionHistoryItem::getTransactionId)
            .containsExactly("tx-1");
    }

    @Test
    void returnsEmptyListForExistingAccountWithNoTransactions() {
        ResponseEntity<TransactionHistoryResponse> response = restTemplate.getForEntity(
            "/api/v1/account/" + EMPTY_ACCOUNT + "/transactions",
            TransactionHistoryResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getAccountNumber()).isEqualTo(EMPTY_ACCOUNT);
        assertThat(response.getBody().getTransactions()).isEmpty();
        assertThat(response.getBody().getTotalElements()).isZero();
        assertThat(response.getBody().getTotalPages()).isZero();
    }

    @Test
    void returnsErrorForUnknownAccount() {
        ResponseEntity<ErrorResponse> response = restTemplate.getForEntity(
            "/api/v1/account/999999999999/transactions",
            ErrorResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo(GlobalErrorCode.ERROR_ENTITY_NOT_FOUND);
    }

    @Test
    void returnsErrorWhenFromIsAfterTo() {
        ResponseEntity<ErrorResponse> response = restTemplate.getForEntity(
            "/api/v1/account/" + PRIMARY_ACCOUNT
                + "/transactions?from=2026-01-25T00:00:00&to=2026-01-10T00:00:00",
            ErrorResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo(GlobalErrorCode.INVALID_DATE_RANGE);
    }
}
