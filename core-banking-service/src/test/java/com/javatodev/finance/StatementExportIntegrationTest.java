package com.javatodev.finance;

import com.javatodev.finance.exception.ErrorResponse;
import com.javatodev.finance.exception.GlobalErrorCode;
import com.javatodev.finance.model.TransactionType;
import com.javatodev.finance.model.dto.response.StatementExportEntry;
import com.javatodev.finance.model.dto.response.StatementExportResponse;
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
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
class StatementExportIntegrationTest {

    private static final String POPULATED_ACCOUNT = "100015003005";
    private static final String EMPTY_ACCOUNT = "100015003006";

    @Autowired
    private BankAccountRepository bankAccountRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private TestRestTemplate restTemplate;

    private final List<Long> createdTransactionIds = new ArrayList<>();

    private Instant tBefore;
    private Instant tFrom;
    private Instant tMid;
    private Instant tTo;
    private Instant tAfter;

    @BeforeEach
    void setUp() {
        BankAccountEntity account = bankAccountRepository.findByNumber(POPULATED_ACCOUNT).orElseThrow();

        tBefore = Instant.parse("2026-01-01T00:00:00Z");
        tFrom   = Instant.parse("2026-01-10T00:00:00Z");
        tMid    = Instant.parse("2026-01-15T12:00:00Z");
        tTo     = Instant.parse("2026-01-20T23:59:59Z");
        tAfter  = Instant.parse("2026-02-01T00:00:00Z");

        saveTx(account, "tx-before", TransactionType.FUND_TRANSFER, new BigDecimal("-10.00"), "REF-BEFORE", tBefore);
        saveTx(account, "tx-at-from", TransactionType.FUND_TRANSFER, new BigDecimal("100.00"), "REF-FROM", tFrom);
        saveTx(account, "tx-mid-1", TransactionType.UTILITY_PAYMENT, new BigDecimal("-25.50"), "INV, \"Q1\"\nNote", tMid);
        saveTx(account, "tx-mid-2", TransactionType.FUND_TRANSFER, new BigDecimal("40.00"), "REF-MID-2", tMid);
        saveTx(account, "tx-at-to", TransactionType.UTILITY_PAYMENT, new BigDecimal("-75.00"), "REF-TO", tTo);
        saveTx(account, "tx-after", TransactionType.FUND_TRANSFER, new BigDecimal("500.00"), "REF-AFTER", tAfter);
    }

    @AfterEach
    void tearDown() {
        transactionRepository.deleteAllById(createdTransactionIds);
        createdTransactionIds.clear();
    }

    private void saveTx(
        BankAccountEntity account,
        String txId,
        TransactionType type,
        BigDecimal amount,
        String reference,
        Instant createdAt
    ) {
        TransactionEntity saved = transactionRepository.save(TransactionEntity.builder()
            .account(account)
            .transactionId(txId)
            .transactionType(type)
            .amount(amount)
            .referenceNumber(reference)
            .createdAt(LocalDateTime.ofInstant(createdAt, ZoneOffset.UTC))
            .build());
        createdTransactionIds.add(saved.getId());
    }

    @Test
    void jsonExport_returnsAllTransactionsMostRecentFirstWithDeterministicTieBreaker() {
        ResponseEntity<StatementExportResponse> response = restTemplate.getForEntity(
            "/api/v1/account/{account}/statement/export?format=json",
            StatementExportResponse.class,
            POPULATED_ACCOUNT
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getContentType().toString()).contains("application/json");
        StatementExportResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getAccountNumber()).isEqualTo(POPULATED_ACCOUNT);
        assertThat(body.getTotalTransactions()).isEqualTo(6);
        assertThat(body.getEntries())
            .extracting(StatementExportEntry::getTransactionId)
            .containsExactly("tx-after", "tx-at-to", "tx-mid-2", "tx-mid-1", "tx-at-from", "tx-before");
    }

    @Test
    void jsonExport_inclusiveDateRangeBoundsIncludeExactFromAndTo() {
        ResponseEntity<StatementExportResponse> response = restTemplate.getForEntity(
            "/api/v1/account/{account}/statement/export?from={from}&to={to}&format=json",
            StatementExportResponse.class,
            POPULATED_ACCOUNT, tFrom.toString(), tTo.toString()
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        StatementExportResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getFrom()).isEqualTo(tFrom);
        assertThat(body.getTo()).isEqualTo(tTo);
        assertThat(body.getTotalTransactions()).isEqualTo(4);
        assertThat(body.getEntries())
            .extracting(StatementExportEntry::getTransactionId)
            .containsExactly("tx-at-to", "tx-mid-2", "tx-mid-1", "tx-at-from");
    }

    @Test
    void jsonExport_exactSingleInstantWindowIncludesMatchingRowsOnly() {
        ResponseEntity<StatementExportResponse> response = restTemplate.getForEntity(
            "/api/v1/account/{account}/statement/export?from={ts}&to={ts}",
            StatementExportResponse.class,
            POPULATED_ACCOUNT, tMid.toString(), tMid.toString()
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getEntries())
            .extracting(StatementExportEntry::getTransactionId)
            .containsExactly("tx-mid-2", "tx-mid-1");
    }

    @Test
    void csvExport_queryParamAndAcceptHeaderProduceEscapedRfc4180Csv() {
        ResponseEntity<String> viaParam = restTemplate.getForEntity(
            "/api/v1/account/{account}/statement/export?from={from}&to={to}&format=csv",
            String.class,
            POPULATED_ACCOUNT, tFrom.toString(), tTo.toString()
        );

        assertThat(viaParam.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(viaParam.getHeaders().getContentType().toString()).contains("text/csv");
        assertThat(viaParam.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
            .contains("statement-" + POPULATED_ACCOUNT + ".csv");

        String expectedCsv =
            "transactionId,transactionType,amount,referenceNumber,createdAt\r\n" +
            "tx-at-to,UTILITY_PAYMENT,-75.00,REF-TO,2026-01-20T23:59:59Z\r\n" +
            "tx-mid-2,FUND_TRANSFER,40.00,REF-MID-2,2026-01-15T12:00:00Z\r\n" +
            "tx-mid-1,UTILITY_PAYMENT,-25.50,\"INV, \"\"Q1\"\"\nNote\",2026-01-15T12:00:00Z\r\n" +
            "tx-at-from,FUND_TRANSFER,100.00,REF-FROM,2026-01-10T00:00:00Z\r\n";

        assertThat(viaParam.getBody()).isEqualTo(expectedCsv);

        HttpHeaders acceptCsv = new HttpHeaders();
        acceptCsv.set(HttpHeaders.ACCEPT, "text/csv");
        ResponseEntity<String> viaAccept = restTemplate.exchange(
            "/api/v1/account/{account}/statement/export?from={from}&to={to}",
            HttpMethod.GET,
            new HttpEntity<>(acceptCsv),
            String.class,
            POPULATED_ACCOUNT, tFrom.toString(), tTo.toString()
        );

        assertThat(viaAccept.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(viaAccept.getHeaders().getContentType().toString()).contains("text/csv");
        assertThat(viaAccept.getBody()).isEqualTo(expectedCsv);
    }

    @Test
    void emptyHistory_returnsEmptyJsonListAndHeaderOnlyCsv() {
        ResponseEntity<StatementExportResponse> jsonResponse = restTemplate.getForEntity(
            "/api/v1/account/{account}/statement/export?format=json",
            StatementExportResponse.class,
            EMPTY_ACCOUNT
        );

        assertThat(jsonResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(jsonResponse.getBody()).isNotNull();
        assertThat(jsonResponse.getBody().getTotalTransactions()).isZero();
        assertThat(jsonResponse.getBody().getEntries()).isEmpty();

        ResponseEntity<String> csvResponse = restTemplate.getForEntity(
            "/api/v1/account/{account}/statement/export?format=csv",
            String.class,
            EMPTY_ACCOUNT
        );

        assertThat(csvResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(csvResponse.getHeaders().getContentType().toString()).contains("text/csv");
        assertThat(csvResponse.getBody()).isEqualTo("transactionId,transactionType,amount,referenceNumber,createdAt\r\n");
    }

    @Test
    void unknownAccount_returnsErrorResponse() {
        ResponseEntity<ErrorResponse> response = restTemplate.getForEntity(
            "/api/v1/account/999999999999/statement/export",
            ErrorResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo(GlobalErrorCode.ERROR_ENTITY_NOT_FOUND);

        HttpHeaders acceptCsvOnly = new HttpHeaders();
        acceptCsvOnly.set(HttpHeaders.ACCEPT, "text/csv");
        ResponseEntity<ErrorResponse> csvAcceptError = restTemplate.exchange(
            "/api/v1/account/999999999999/statement/export",
            HttpMethod.GET,
            new HttpEntity<>(acceptCsvOnly),
            ErrorResponse.class
        );

        assertThat(csvAcceptError.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(csvAcceptError.getHeaders().getContentType().toString()).contains("application/json");
        assertThat(csvAcceptError.getBody()).isNotNull();
        assertThat(csvAcceptError.getBody().getCode()).isEqualTo(GlobalErrorCode.ERROR_ENTITY_NOT_FOUND);
    }

    @Test
    void invalidRangeAndUnsupportedFormat_returnBadRequestErrorResponse() {
        ResponseEntity<ErrorResponse> badRange = restTemplate.getForEntity(
            "/api/v1/account/{account}/statement/export?from={from}&to={to}",
            ErrorResponse.class,
            POPULATED_ACCOUNT, tTo.toString(), tFrom.toString()
        );

        assertThat(badRange.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badRange.getBody()).isNotNull();
        assertThat(badRange.getBody().getCode()).isEqualTo(GlobalErrorCode.INVALID_STATEMENT_REQUEST);

        ResponseEntity<ErrorResponse> badFormat = restTemplate.getForEntity(
            "/api/v1/account/{account}/statement/export?format=xml",
            ErrorResponse.class,
            POPULATED_ACCOUNT
        );

        assertThat(badFormat.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badFormat.getBody()).isNotNull();
        assertThat(badFormat.getBody().getCode()).isEqualTo(GlobalErrorCode.INVALID_STATEMENT_REQUEST);

        ResponseEntity<ErrorResponse> blankFormat = restTemplate.getForEntity(
            "/api/v1/account/{account}/statement/export?format=",
            ErrorResponse.class,
            POPULATED_ACCOUNT
        );

        assertThat(blankFormat.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(blankFormat.getBody()).isNotNull();
        assertThat(blankFormat.getBody().getCode()).isEqualTo(GlobalErrorCode.INVALID_STATEMENT_REQUEST);
    }
}
