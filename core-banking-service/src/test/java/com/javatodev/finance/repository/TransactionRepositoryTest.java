package com.javatodev.finance.repository;

import com.javatodev.finance.model.TransactionType;
import com.javatodev.finance.model.entity.BankAccountEntity;
import com.javatodev.finance.model.entity.TransactionEntity;
import org.junit.jupiter.api.AfterEach;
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
class TransactionRepositoryTest {

    @Autowired
    private BankAccountRepository bankAccountRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private TestRestTemplate restTemplate;

    private final List<Long> createdTransactionIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        if (!createdTransactionIds.isEmpty()) {
            transactionRepository.deleteAllById(createdTransactionIds);
            createdTransactionIds.clear();
        }
    }

    @Test
    void persistsAndQueriesTransactionsNewestFirstAgainstFlywaySchema() {
        BankAccountEntity primaryAccount = bankAccountRepository.findByNumber("100015003005").orElseThrow();
        BankAccountEntity otherAccount = bankAccountRepository.findByNumber("100015003006").orElseThrow();

        LocalDateTime oldestTime = LocalDateTime.of(2026, 1, 5, 8, 0, 0);
        LocalDateTime middleTime = LocalDateTime.of(2026, 1, 15, 12, 30, 0);
        LocalDateTime newestTime = LocalDateTime.of(2026, 1, 25, 19, 45, 0);

        TransactionEntity oldest = saveTx(TransactionEntity.builder()
            .account(primaryAccount)
            .amount(new BigDecimal("-10.00"))
            .transactionType(TransactionType.FUND_TRANSFER)
            .referenceNumber("REF-OLDEST")
            .transactionId("tx-oldest")
            .createdAt(oldestTime)
            .build());

        TransactionEntity newest = saveTx(TransactionEntity.builder()
            .account(primaryAccount)
            .amount(new BigDecimal("-30.00"))
            .transactionType(TransactionType.UTILITY_PAYMENT)
            .referenceNumber("REF-NEWEST")
            .transactionId("tx-newest")
            .createdAt(newestTime)
            .build());

        TransactionEntity middle = saveTx(TransactionEntity.builder()
            .account(primaryAccount)
            .amount(new BigDecimal("20.00"))
            .transactionType(TransactionType.FUND_TRANSFER)
            .referenceNumber("REF-MIDDLE")
            .transactionId("tx-middle")
            .createdAt(middleTime)
            .build());

        saveTx(TransactionEntity.builder()
            .account(otherAccount)
            .amount(new BigDecimal("99.00"))
            .transactionType(TransactionType.FUND_TRANSFER)
            .referenceNumber("REF-OTHER")
            .transactionId("tx-other")
            .createdAt(newestTime.plusHours(1))
            .build());

        List<TransactionEntity> queried = transactionRepository
            .findByAccountNumberOrderByCreatedAtDescIdDesc("100015003005");

        assertThat(queried)
            .extracting(TransactionEntity::getId)
            .containsExactly(newest.getId(), middle.getId(), oldest.getId());
        assertThat(queried)
            .extracting(TransactionEntity::getCreatedAt)
            .containsExactly(newestTime, middleTime, oldestTime);

        ResponseEntity<String> filteredResponse = restTemplate.getForEntity(
            "/api/v1/account/100015003005/transactions?from=2026-01-15T12:30:00&to=2026-01-25T19:45:00&type=UTILITY_PAYMENT&page=0&size=10",
            String.class
        );
        assertThat(filteredResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(filteredResponse.getBody())
            .contains("REF-NEWEST")
            .doesNotContain("REF-MIDDLE")
            .doesNotContain("REF-OLDEST")
            .doesNotContain("REF-OTHER");

        ResponseEntity<String> unknownAccountResponse = restTemplate.getForEntity(
            "/api/v1/account/999999999999/transactions",
            String.class
        );
        assertThat(unknownAccountResponse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(unknownAccountResponse.getBody()).contains("1000");
    }

    @Test
    void prePersistPopulatesCreatedAtWhenNotProvided() {
        BankAccountEntity account = bankAccountRepository.findByNumber("100015003007").orElseThrow();

        TransactionEntity saved = saveTx(TransactionEntity.builder()
            .account(account)
            .amount(new BigDecimal("-15.00"))
            .transactionType(TransactionType.FUND_TRANSFER)
            .referenceNumber("REF-AUTO-TS")
            .transactionId("tx-auto-ts")
            .build());

        TransactionEntity reloaded = transactionRepository.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.getCreatedAt()).isNotNull();
    }

    private TransactionEntity saveTx(TransactionEntity entity) {
        TransactionEntity saved = transactionRepository.save(entity);
        createdTransactionIds.add(saved.getId());
        return saved;
    }
}
