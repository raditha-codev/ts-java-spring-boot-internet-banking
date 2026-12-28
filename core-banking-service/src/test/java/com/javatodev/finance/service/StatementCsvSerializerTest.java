package com.javatodev.finance.service;

import com.javatodev.finance.exception.InvalidStatementRequestException;
import com.javatodev.finance.model.StatementExportFormat;
import com.javatodev.finance.model.TransactionType;
import com.javatodev.finance.model.dto.response.StatementExportEntry;
import com.javatodev.finance.model.dto.response.StatementExportResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StatementCsvSerializerTest {

    @Test
    void toCsv_emptyEntries_returnsHeaderOnly() {
        StatementExportResponse response = StatementExportResponse.builder()
            .accountNumber("100015003000")
            .totalTransactions(0)
            .entries(List.of())
            .build();

        String csv = StatementCsvSerializer.toCsv(response);
        assertEquals("transactionId,transactionType,amount,referenceNumber,createdAt\r\n", csv);
    }

    @Test
    void toCsv_formatsRowsWithPlainAmountsAndIsoTimestamps() {
        Instant t1 = Instant.parse("2026-01-15T10:30:00Z");
        Instant t2 = Instant.parse("2026-01-14T08:00:00Z");

        List<StatementExportEntry> entries = List.of(
            StatementExportEntry.builder()
                .transactionId("tx-2")
                .transactionType(TransactionType.UTILITY_PAYMENT)
                .amount(new BigDecimal("-50.25"))
                .referenceNumber("REF-200")
                .createdAt(t1)
                .build(),
            StatementExportEntry.builder()
                .transactionId("tx-1")
                .transactionType(TransactionType.FUND_TRANSFER)
                .amount(new BigDecimal("1000.00"))
                .referenceNumber("100015003001")
                .createdAt(t2)
                .build()
        );

        String csv = StatementCsvSerializer.toCsv(entries);
        String expected =
            "transactionId,transactionType,amount,referenceNumber,createdAt\r\n" +
            "tx-2,UTILITY_PAYMENT,-50.25,REF-200,2026-01-15T10:30:00Z\r\n" +
            "tx-1,FUND_TRANSFER,1000.00,100015003001,2026-01-14T08:00:00Z\r\n";

        assertEquals(expected, csv);
    }

    @Test
    void toCsv_escapesCommasQuotesAndNewlinesPerRfc4180() {
        Instant ts = Instant.parse("2026-02-01T00:00:00Z");
        StatementExportEntry entry = StatementExportEntry.builder()
            .transactionId("tx,special")
            .transactionType(TransactionType.UTILITY_PAYMENT)
            .amount(new BigDecimal("-12.50"))
            .referenceNumber("INV, \"Q4\"\nLine2")
            .createdAt(ts)
            .build();

        String csv = StatementCsvSerializer.toCsv(List.of(entry));
        String expected =
            "transactionId,transactionType,amount,referenceNumber,createdAt\r\n" +
            "\"tx,special\",UTILITY_PAYMENT,-12.50,\"INV, \"\"Q4\"\"\nLine2\",2026-02-01T00:00:00Z\r\n";

        assertEquals(expected, csv);
    }

    @Test
    void toCsv_neutralizesFormulaInjectionInTextFieldsWithoutAlteringNegativeAmounts() {
        Instant ts = Instant.parse("2026-02-01T00:00:00Z");
        StatementExportEntry entry = StatementExportEntry.builder()
            .transactionId("+tx-1")
            .transactionType(TransactionType.UTILITY_PAYMENT)
            .amount(new BigDecimal("-42.00"))
            .referenceNumber("=CMD|'/C calc'!A0")
            .createdAt(ts)
            .build();

        String csv = StatementCsvSerializer.toCsv(List.of(entry));
        String expected =
            "transactionId,transactionType,amount,referenceNumber,createdAt\r\n" +
            "'+tx-1,UTILITY_PAYMENT,-42.00,'=CMD|'/C calc'!A0,2026-02-01T00:00:00Z\r\n";

        assertEquals(expected, csv);
    }

    @Test
    void toCsv_handlesNullFieldsGracefully() {
        StatementExportEntry entry = StatementExportEntry.builder().build();
        String csv = StatementCsvSerializer.toCsv(List.of(entry));
        assertEquals("transactionId,transactionType,amount,referenceNumber,createdAt\r\n,,,,\r\n", csv);
    }

    @Test
    void formatResolve_supportsQueryParamAndAcceptHeaderNegotiation() {
        assertEquals(StatementExportFormat.JSON, StatementExportFormat.resolve("json", null));
        assertEquals(StatementExportFormat.CSV, StatementExportFormat.resolve("CSV", "application/json"));
        assertEquals(StatementExportFormat.CSV, StatementExportFormat.resolve(null, "text/csv"));
        assertEquals(StatementExportFormat.CSV, StatementExportFormat.resolve(null, "text/csv;q=0.9, application/json;q=0.5"));
        assertEquals(StatementExportFormat.JSON, StatementExportFormat.resolve(null, "application/json, text/csv;q=0"));
        assertEquals(StatementExportFormat.JSON, StatementExportFormat.resolve(null, "text/csv;q=0"));
        assertEquals(StatementExportFormat.JSON, StatementExportFormat.resolve(null, "application/json;q=1.0, text/csv;q=0.5"));
        assertEquals(StatementExportFormat.JSON, StatementExportFormat.resolve(null, "application/json"));
        assertEquals(StatementExportFormat.JSON, StatementExportFormat.resolve(null, null));
        assertThrows(InvalidStatementRequestException.class, () -> StatementExportFormat.resolve("xml", null));
        assertThrows(InvalidStatementRequestException.class, () -> StatementExportFormat.resolve("", null));
        assertThrows(InvalidStatementRequestException.class, () -> StatementExportFormat.resolve("   ", null));
    }
}
