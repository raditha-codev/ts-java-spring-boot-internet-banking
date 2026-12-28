package com.javatodev.finance.service;

import com.javatodev.finance.exception.EntityNotFoundException;
import com.javatodev.finance.exception.GlobalErrorCode;
import com.javatodev.finance.exception.InsufficientFundsException;
import com.javatodev.finance.exception.InvalidPeriodException;
import com.javatodev.finance.exception.InvalidStatementRequestException;
import com.javatodev.finance.exception.SimpleBankingGlobalException;
import com.javatodev.finance.model.TransactionType;
import com.javatodev.finance.model.dto.BankAccount;
import com.javatodev.finance.model.dto.UtilityAccount;
import com.javatodev.finance.model.dto.request.FundTransferRequest;
import com.javatodev.finance.model.dto.request.UtilityPaymentRequest;
import com.javatodev.finance.model.dto.response.AccountBalanceAsOfResponse;
import com.javatodev.finance.model.dto.response.FundTransferResponse;
import com.javatodev.finance.model.dto.response.StatementExportResponse;
import com.javatodev.finance.model.dto.response.StatementSummaryResponse;
import com.javatodev.finance.model.dto.response.TransactionHistoryResponse;
import com.javatodev.finance.model.dto.response.TransactionTypeSummary;
import com.javatodev.finance.model.dto.response.UtilityPaymentResponse;
import com.javatodev.finance.model.entity.BankAccountEntity;
import com.javatodev.finance.model.entity.TransactionEntity;
import com.javatodev.finance.repository.BankAccountRepository;
import com.javatodev.finance.repository.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TransactionServiceTest {
    private AccountService accountService;
    private BankAccountRepository bankAccountRepository;
    private TransactionRepository transactionRepository;
    private TransactionService transactionService;

    @BeforeEach
    void setUp() {
        accountService = mock(AccountService.class);
        bankAccountRepository = mock(BankAccountRepository.class);
        transactionRepository = mock(TransactionRepository.class);
        transactionService = new TransactionService(accountService, bankAccountRepository, transactionRepository);
    }

    @Test
    void fundTransfer_success() {
        FundTransferRequest request = new FundTransferRequest();
        request.setFromAccount("A1");
        request.setToAccount("A2");
        request.setAmount(BigDecimal.valueOf(100));

        BankAccount from = new BankAccount();
        from.setNumber("A1");
        from.setActualBalance(BigDecimal.valueOf(200));
        BankAccount to = new BankAccount();
        to.setNumber("A2");
        to.setActualBalance(BigDecimal.valueOf(50));

        when(accountService.readBankAccount("A1")).thenReturn(from);
        when(accountService.readBankAccount("A2")).thenReturn(to);
        BankAccountEntity fromEntity = new BankAccountEntity();
        fromEntity.setNumber("A1");
        fromEntity.setActualBalance(BigDecimal.valueOf(200));
        BankAccountEntity toEntity = new BankAccountEntity();
        toEntity.setNumber("A2");
        toEntity.setActualBalance(BigDecimal.valueOf(50));
        when(bankAccountRepository.findByNumber("A1")).thenReturn(Optional.of(fromEntity));
        when(bankAccountRepository.findByNumber("A2")).thenReturn(Optional.of(toEntity));

        FundTransferResponse response = transactionService.fundTransfer(request);
        assertNotNull(response.getTransactionId());
        assertEquals("Transaction successfully completed", response.getMessage());
    }

    @Test
    void fundTransfer_insufficientFunds() {
        FundTransferRequest request = new FundTransferRequest();
        request.setFromAccount("A1");
        request.setToAccount("A2");
        request.setAmount(BigDecimal.valueOf(300));
        BankAccount from = new BankAccount();
        from.setNumber("A1");
        from.setActualBalance(BigDecimal.valueOf(200));
        BankAccount to = new BankAccount();
        to.setNumber("A2");
        to.setActualBalance(BigDecimal.valueOf(50));
        when(accountService.readBankAccount("A1")).thenReturn(from);
        when(accountService.readBankAccount("A2")).thenReturn(to);
        assertThrows(InsufficientFundsException.class, () -> transactionService.fundTransfer(request));
    }

    @Test
    void fundTransfer_accountNotFound() {
        FundTransferRequest request = new FundTransferRequest();
        request.setFromAccount("A1");
        request.setToAccount("A2");
        request.setAmount(BigDecimal.valueOf(100));
        when(accountService.readBankAccount("A1")).thenThrow(EntityNotFoundException.class);
        assertThrows(EntityNotFoundException.class, () -> transactionService.fundTransfer(request));
    }

    @Test
    void utilPayment_success() {
        UtilityPaymentRequest request = new UtilityPaymentRequest();
        request.setAccount("A1");
        request.setProviderId(1L);
        request.setAmount(BigDecimal.valueOf(50));
        request.setReferenceNumber("REF123");
        BankAccount from = new BankAccount();
        from.setNumber("A1");
        from.setActualBalance(BigDecimal.valueOf(100));
        UtilityAccount utility = new UtilityAccount();
        utility.setId(1L);
        when(accountService.readBankAccount("A1")).thenReturn(from);
        when(accountService.readUtilityAccount(1L)).thenReturn(utility);
        BankAccountEntity fromEntity = new BankAccountEntity();
        fromEntity.setNumber("A1");
        fromEntity.setActualBalance(BigDecimal.valueOf(100));
        fromEntity.setAvailableBalance(BigDecimal.valueOf(100));
        when(bankAccountRepository.findByNumber("A1")).thenReturn(Optional.of(fromEntity));
        UtilityPaymentResponse response = transactionService.utilPayment(request);
        assertNotNull(response.getTransactionId());
        assertEquals("Utility payment successfully completed", response.getMessage());
    }

    @Test
    void utilPayment_insufficientFunds() {
        UtilityPaymentRequest request = new UtilityPaymentRequest();
        request.setAccount("A1");
        request.setProviderId(1L);
        request.setAmount(BigDecimal.valueOf(150));
        BankAccount from = new BankAccount();
        from.setNumber("A1");
        from.setActualBalance(BigDecimal.valueOf(100));
        when(accountService.readBankAccount("A1")).thenReturn(from);
        assertThrows(InsufficientFundsException.class, () -> transactionService.utilPayment(request));
    }

    @Test
    void utilPayment_accountNotFound() {
        UtilityPaymentRequest request = new UtilityPaymentRequest();
        request.setAccount("A1");
        request.setProviderId(1L);
        request.setAmount(BigDecimal.valueOf(50));
        when(accountService.readBankAccount("A1")).thenThrow(EntityNotFoundException.class);
        assertThrows(EntityNotFoundException.class, () -> transactionService.utilPayment(request));
    }

    @Test
    void internalFundTransfer_success() {
        BankAccount from = new BankAccount();
        from.setNumber("A1");
        from.setActualBalance(BigDecimal.valueOf(200));
        BankAccount to = new BankAccount();
        to.setNumber("A2");
        to.setActualBalance(BigDecimal.valueOf(50));
        BankAccountEntity fromEntity = new BankAccountEntity();
        fromEntity.setNumber("A1");
        fromEntity.setActualBalance(BigDecimal.valueOf(200));
        fromEntity.setAvailableBalance(BigDecimal.valueOf(200));
        BankAccountEntity toEntity = new BankAccountEntity();
        toEntity.setNumber("A2");
        toEntity.setActualBalance(BigDecimal.valueOf(50));
        toEntity.setAvailableBalance(BigDecimal.valueOf(50));
        when(bankAccountRepository.findByNumber("A1")).thenReturn(Optional.of(fromEntity));
        when(bankAccountRepository.findByNumber("A2")).thenReturn(Optional.of(toEntity));
        String transactionId = transactionService.internalFundTransfer(from, to, BigDecimal.valueOf(100));
        assertNotNull(transactionId);
        verify(bankAccountRepository, times(2)).save(any(BankAccountEntity.class));
        verify(transactionRepository, times(2)).save(any(TransactionEntity.class));
    }

    @Test
    void internalFundTransfer_entityNotFound() {
        BankAccount from = new BankAccount();
        from.setNumber("A1");
        BankAccount to = new BankAccount();
        to.setNumber("A2");
        when(bankAccountRepository.findByNumber("A1")).thenReturn(Optional.empty());
        assertThrows(EntityNotFoundException.class, () -> transactionService.internalFundTransfer(from, to, BigDecimal.valueOf(100)));
    }

    @Test
    void validateBalance_throwsException() {
        BankAccount account = new BankAccount();
        account.setNumber("A1");
        account.setActualBalance(BigDecimal.valueOf(50));
        when(accountService.readBankAccount("A1")).thenReturn(account);
        assertThrows(InsufficientFundsException.class, () -> {
            transactionService.fundTransfer(new FundTransferRequest("A1", "A2", BigDecimal.valueOf(100)));
        });
    }
    @Test
    void exportStatement_returnsProjectedEntriesInRepositoryOrder() {
        BankAccountEntity account = new BankAccountEntity();
        account.setNumber("A1");
        Instant from = Instant.parse("2026-01-01T00:00:00Z");
        Instant to = Instant.parse("2026-01-31T23:59:59Z");
        LocalDateTime fromUtc = LocalDateTime.ofInstant(from, ZoneOffset.UTC);
        LocalDateTime toUtc = LocalDateTime.ofInstant(to, ZoneOffset.UTC);
        LocalDateTime newer = LocalDateTime.of(2026, 1, 20, 10, 0, 0);
        LocalDateTime older = LocalDateTime.of(2026, 1, 5, 9, 0, 0);

        TransactionEntity txNewer = TransactionEntity.builder()
            .id(2L)
            .transactionId("tx-2")
            .transactionType(TransactionType.UTILITY_PAYMENT)
            .amount(new BigDecimal("-40.00"))
            .referenceNumber("REF-2")
            .createdAt(newer)
            .account(account)
            .build();
        TransactionEntity txOlder = TransactionEntity.builder()
            .id(1L)
            .transactionId("tx-1")
            .transactionType(TransactionType.FUND_TRANSFER)
            .amount(new BigDecimal("200.00"))
            .referenceNumber("REF-1")
            .createdAt(older)
            .account(account)
            .build();

        when(bankAccountRepository.findByNumber("A1")).thenReturn(Optional.of(account));
        when(transactionRepository.findStatementTransactions("A1", fromUtc, toUtc)).thenReturn(List.of(txNewer, txOlder));

        StatementExportResponse response = transactionService.exportStatement("A1", from, to);

        assertEquals("A1", response.getAccountNumber());
        assertEquals(from, response.getFrom());
        assertEquals(to, response.getTo());
        assertNotNull(response.getExportedAt());
        assertEquals(2, response.getTotalTransactions());
        assertEquals("tx-2", response.getEntries().get(0).getTransactionId());
        assertEquals(new BigDecimal("-40.00"), response.getEntries().get(0).getAmount());
        assertEquals("tx-1", response.getEntries().get(1).getTransactionId());
    }

    @Test
    void exportStatement_emptyHistory_returnsZeroEntries() {
        BankAccountEntity account = new BankAccountEntity();
        account.setNumber("A1");
        when(bankAccountRepository.findByNumber("A1")).thenReturn(Optional.of(account));
        when(transactionRepository.findStatementTransactions("A1", null, null)).thenReturn(List.of());

        StatementExportResponse response = transactionService.exportStatement("A1", null, null);

        assertEquals("A1", response.getAccountNumber());
        assertEquals(0, response.getTotalTransactions());
        assertTrue(response.getEntries().isEmpty());
    }

    @Test
    void exportStatement_unknownAccount_throwsEntityNotFound() {
        when(bankAccountRepository.findByNumber("UNKNOWN")).thenReturn(Optional.empty());

        assertThrows(EntityNotFoundException.class, () -> transactionService.exportStatement("UNKNOWN", null, null));
        verify(transactionRepository, never()).findStatementTransactions(any(), any(), any());
    }

    @Test
    void exportStatement_fromAfterTo_throwsInvalidStatementRequest() {
        Instant from = Instant.parse("2026-02-01T00:00:00Z");
        Instant to = Instant.parse("2026-01-01T00:00:00Z");

        assertThrows(InvalidStatementRequestException.class, () -> transactionService.exportStatement("A1", from, to));
        verify(bankAccountRepository, never()).findByNumber(any());
        verify(transactionRepository, never()).findStatementTransactions(any(), any(), any());
    }

    @Test
    void exportStatementCsv_formatsHeaderAndEscapedRows() {
        BankAccountEntity account = new BankAccountEntity();
        account.setNumber("A1");
        LocalDateTime ts = LocalDateTime.of(2026, 1, 15, 12, 0, 0);
        TransactionEntity tx = TransactionEntity.builder()
            .id(1L)
            .transactionId("tx-1")
            .transactionType(TransactionType.UTILITY_PAYMENT)
            .amount(new BigDecimal("-15.00"))
            .referenceNumber("BILL, \"JAN\"")
            .createdAt(ts)
            .account(account)
            .build();

        when(bankAccountRepository.findByNumber("A1")).thenReturn(Optional.of(account));
        when(transactionRepository.findStatementTransactions("A1", null, null)).thenReturn(List.of(tx));

        String csv = transactionService.exportStatementCsv("A1", null, null);
        assertEquals(
            "transactionId,transactionType,amount,referenceNumber,createdAt\r\n" +
            "tx-1,UTILITY_PAYMENT,-15.00,\"BILL, \"\"JAN\"\"\",2026-01-15T12:00:00Z\r\n",
            csv
        );
    }

    @Test
    void getBalanceAsOf_reversesMixedTransactionsAfterAsOf() {
        LocalDateTime asOf = LocalDateTime.of(2026, 1, 15, 12, 0, 0);
        BankAccountEntity account = new BankAccountEntity();
        account.setNumber("100015003000");
        account.setActualBalance(new BigDecimal("100250.00"));

        TransactionEntity laterDebit = TransactionEntity.builder()
            .id(3L)
            .amount(new BigDecimal("-50.00"))
            .transactionType(TransactionType.UTILITY_PAYMENT)
            .createdAt(LocalDateTime.of(2026, 1, 20, 15, 0, 0))
            .account(account)
            .build();
        TransactionEntity laterCredit = TransactionEntity.builder()
            .id(2L)
            .amount(new BigDecimal("500.00"))
            .transactionType(TransactionType.FUND_TRANSFER)
            .createdAt(LocalDateTime.of(2026, 1, 16, 9, 30, 0))
            .account(account)
            .build();

        when(bankAccountRepository.findByNumber("100015003000")).thenReturn(Optional.of(account));
        when(transactionRepository.findByAccountNumberAndCreatedAtAfterOrderByCreatedAtDescIdDesc("100015003000", asOf))
            .thenReturn(List.of(laterDebit, laterCredit));

        AccountBalanceAsOfResponse response = transactionService.getBalanceAsOf("100015003000", asOf);

        assertEquals("100015003000", response.getAccountNumber());
        assertEquals(asOf, response.getAsOf());
        assertEquals(0, new BigDecimal("99800.00").compareTo(response.getBalanceAsOf()));
        assertEquals(0, new BigDecimal("100250.00").compareTo(response.getCurrentBalance()));
        assertEquals(2, response.getReversedTransactionCount());
    }

    @Test
    void getBalanceAsOf_noTransactionsAfterAsOf_returnsCurrentBalance() {
        LocalDateTime asOf = LocalDateTime.of(2026, 1, 25, 0, 0, 0);
        BankAccountEntity account = new BankAccountEntity();
        account.setNumber("100015003000");
        account.setActualBalance(new BigDecimal("100250.00"));

        when(bankAccountRepository.findByNumber("100015003000")).thenReturn(Optional.of(account));
        when(transactionRepository.findByAccountNumberAndCreatedAtAfterOrderByCreatedAtDescIdDesc("100015003000", asOf))
            .thenReturn(Collections.emptyList());

        AccountBalanceAsOfResponse response = transactionService.getBalanceAsOf("100015003000", asOf);

        assertEquals(0, new BigDecimal("100250.00").compareTo(response.getBalanceAsOf()));
        assertEquals(0, new BigDecimal("100250.00").compareTo(response.getCurrentBalance()));
        assertEquals(0, response.getReversedTransactionCount());
    }

    @Test
    void getBalanceAsOf_beforeAllHistory_recoversOpeningBalance() {
        LocalDateTime asOf = LocalDateTime.of(2026, 1, 1, 0, 0, 0);
        BankAccountEntity account = new BankAccountEntity();
        account.setNumber("100015003000");
        account.setActualBalance(new BigDecimal("100250.00"));

        List<TransactionEntity> allTransactions = List.of(
            TransactionEntity.builder().id(3L).amount(new BigDecimal("-50.00")).createdAt(LocalDateTime.of(2026, 1, 20, 15, 0)).account(account).build(),
            TransactionEntity.builder().id(2L).amount(new BigDecimal("500.00")).createdAt(LocalDateTime.of(2026, 1, 15, 12, 0)).account(account).build(),
            TransactionEntity.builder().id(1L).amount(new BigDecimal("-200.00")).createdAt(LocalDateTime.of(2026, 1, 10, 10, 0)).account(account).build()
        );

        when(bankAccountRepository.findByNumber("100015003000")).thenReturn(Optional.of(account));
        when(transactionRepository.findByAccountNumberAndCreatedAtAfterOrderByCreatedAtDescIdDesc("100015003000", asOf))
            .thenReturn(allTransactions);

        AccountBalanceAsOfResponse response = transactionService.getBalanceAsOf("100015003000", asOf);

        assertEquals(0, new BigDecimal("100000.00").compareTo(response.getBalanceAsOf()));
        assertEquals(3, response.getReversedTransactionCount());
    }

    @Test
    void getBalanceAsOf_unknownAccount_throwsEntityNotFoundException() {
        LocalDateTime asOf = LocalDateTime.of(2026, 1, 15, 12, 0, 0);
        when(bankAccountRepository.findByNumber("UNKNOWN")).thenReturn(Optional.empty());

        assertThrows(EntityNotFoundException.class, () -> transactionService.getBalanceAsOf("UNKNOWN", asOf));
        verifyNoInteractions(transactionRepository);
    }

    @Test
    void getBalanceAsOf_nullAsOf_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException.class, () -> transactionService.getBalanceAsOf("100015003000", null));
        verifyNoInteractions(bankAccountRepository, transactionRepository);
    }

    @Test
    void getTransactionHistory_returnsMappedPage() {
        BankAccountEntity accountEntity = new BankAccountEntity();
        accountEntity.setNumber("A1");
        when(bankAccountRepository.findByNumber("A1")).thenReturn(Optional.of(accountEntity));

        LocalDateTime newer = LocalDateTime.of(2026, 1, 20, 14, 0, 0);
        LocalDateTime older = LocalDateTime.of(2026, 1, 10, 9, 0, 0);
        TransactionEntity txNew = TransactionEntity.builder()
            .id(2L)
            .transactionId("tx-2")
            .transactionType(TransactionType.UTILITY_PAYMENT)
            .amount(new BigDecimal("-50.00"))
            .referenceNumber("REF-2")
            .createdAt(newer)
            .account(accountEntity)
            .build();
        TransactionEntity txOld = TransactionEntity.builder()
            .id(1L)
            .transactionId("tx-1")
            .transactionType(TransactionType.FUND_TRANSFER)
            .amount(new BigDecimal("100.00"))
            .referenceNumber("REF-1")
            .createdAt(older)
            .account(accountEntity)
            .build();

        Pageable expectedPageable = PageRequest.of(0, 10);
        Page<TransactionEntity> page = new PageImpl<>(List.of(txNew, txOld), expectedPageable, 2);
        when(transactionRepository.findTransactionHistory("A1", null, null, null, expectedPageable))
            .thenReturn(page);

        TransactionHistoryResponse response = transactionService.getTransactionHistory(
            "A1", null, null, null, expectedPageable
        );

        assertEquals("A1", response.getAccountNumber());
        assertEquals(2, response.getTransactions().size());
        assertEquals("tx-2", response.getTransactions().get(0).getTransactionId());
        assertEquals(TransactionType.UTILITY_PAYMENT, response.getTransactions().get(0).getTransactionType());
        assertEquals(new BigDecimal("-50.00"), response.getTransactions().get(0).getAmount());
        assertEquals(newer, response.getTransactions().get(0).getCreatedAt());
        assertEquals("tx-1", response.getTransactions().get(1).getTransactionId());
        assertEquals(0, response.getPage());
        assertEquals(10, response.getSize());
        assertEquals(2, response.getTotalElements());
        assertEquals(1, response.getTotalPages());
    }

    @Test
    void getTransactionHistory_emptyResult() {
        BankAccountEntity accountEntity = new BankAccountEntity();
        accountEntity.setNumber("A1");
        when(bankAccountRepository.findByNumber("A1")).thenReturn(Optional.of(accountEntity));

        Pageable pageable = PageRequest.of(0, 20);
        when(transactionRepository.findTransactionHistory("A1", null, null, null, pageable))
            .thenReturn(Page.empty(pageable));

        TransactionHistoryResponse response = transactionService.getTransactionHistory(
            "A1", null, null, null, pageable
        );

        assertEquals("A1", response.getAccountNumber());
        assertTrue(response.getTransactions().isEmpty());
        assertEquals(0, response.getTotalElements());
        assertEquals(0, response.getTotalPages());
    }

    @Test
    void getTransactionHistory_forwardsFiltersAndStripsClientSort() {
        BankAccountEntity accountEntity = new BankAccountEntity();
        accountEntity.setNumber("A1");
        when(bankAccountRepository.findByNumber("A1")).thenReturn(Optional.of(accountEntity));

        LocalDateTime from = LocalDateTime.of(2026, 1, 1, 0, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 1, 31, 23, 59, 59);
        Pageable clientPageable = PageRequest.of(1, 5, Sort.by("amount").ascending());

        when(transactionRepository.findTransactionHistory(
            eq("A1"), eq(from), eq(to), eq(TransactionType.FUND_TRANSFER), any(Pageable.class)
        )).thenReturn(Page.empty(PageRequest.of(1, 5)));

        transactionService.getTransactionHistory("A1", from, to, TransactionType.FUND_TRANSFER, clientPageable);

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(transactionRepository).findTransactionHistory(
            eq("A1"), eq(from), eq(to), eq(TransactionType.FUND_TRANSFER), pageableCaptor.capture()
        );
        assertEquals(1, pageableCaptor.getValue().getPageNumber());
        assertEquals(5, pageableCaptor.getValue().getPageSize());
        assertTrue(pageableCaptor.getValue().getSort().isUnsorted());
    }

    @Test
    void getTransactionHistory_unknownAccountThrowsEntityNotFound() {
        when(bankAccountRepository.findByNumber("UNKNOWN")).thenReturn(Optional.empty());

        assertThrows(EntityNotFoundException.class, () ->
            transactionService.getTransactionHistory("UNKNOWN", null, null, null, PageRequest.of(0, 20))
        );
        verifyNoInteractions(transactionRepository);
    }

    @Test
    void getTransactionHistory_invalidDateRangeThrowsException() {
        LocalDateTime from = LocalDateTime.of(2026, 2, 1, 0, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 1, 1, 0, 0, 0);

        SimpleBankingGlobalException ex = assertThrows(SimpleBankingGlobalException.class, () ->
            transactionService.getTransactionHistory("A1", from, to, null, PageRequest.of(0, 20))
        );

        assertEquals(GlobalErrorCode.INVALID_DATE_RANGE, ex.getCode());
        verifyNoInteractions(bankAccountRepository);
        verifyNoInteractions(transactionRepository);
    }

    @Test
    void getStatementSummary_aggregatesCreditsDebitsAndCountsByTypeInDeterministicOrder() {
        BankAccount account = new BankAccount();
        account.setNumber("A1");
        when(accountService.readBankAccount("A1")).thenReturn(account);

        LocalDateTime expectedStart = LocalDateTime.of(2026, 3, 1, 0, 0, 0);
        LocalDateTime expectedEnd = LocalDateTime.of(2026, 3, 31, 23, 59, 59, 999_999_000);

        List<TransactionEntity> rows = List.of(
            TransactionEntity.builder()
                .transactionType(TransactionType.UTILITY_PAYMENT)
                .amount(new BigDecimal("-50.50"))
                .createdAt(LocalDateTime.of(2026, 3, 20, 14, 0))
                .build(),
            TransactionEntity.builder()
                .transactionType(TransactionType.FUND_TRANSFER)
                .amount(new BigDecimal("-125.00"))
                .createdAt(LocalDateTime.of(2026, 3, 15, 12, 0))
                .build(),
            TransactionEntity.builder()
                .transactionType(TransactionType.FUND_TRANSFER)
                .amount(new BigDecimal("500.00"))
                .createdAt(LocalDateTime.of(2026, 3, 1, 0, 0))
                .build()
        );
        when(transactionRepository.findByAccountNumberAndCreatedAtBetweenOrderByCreatedAtDesc("A1", expectedStart, expectedEnd))
            .thenReturn(rows);

        StatementSummaryResponse summary = transactionService.getStatementSummary("A1", YearMonth.of(2026, 3), null, null);

        assertEquals("A1", summary.getAccountNumber());
        assertEquals(expectedStart, summary.getPeriodStart());
        assertEquals(expectedEnd, summary.getPeriodEnd());
        assertEquals(3, summary.getTotalTransactionCount());
        assertEquals(new BigDecimal("500.00"), summary.getTotalCredits());
        assertEquals(new BigDecimal("175.50"), summary.getTotalDebits());
        assertEquals(new BigDecimal("324.50"), summary.getNetAmount());

        assertEquals(2, summary.getTotalsByType().size());
        TransactionTypeSummary first = summary.getTotalsByType().get(0);
        assertEquals(TransactionType.FUND_TRANSFER, first.getTransactionType());
        assertEquals(2, first.getTransactionCount());
        assertEquals(new BigDecimal("500.00"), first.getTotalCredits());
        assertEquals(new BigDecimal("125.00"), first.getTotalDebits());
        assertEquals(new BigDecimal("375.00"), first.getNetAmount());

        TransactionTypeSummary second = summary.getTotalsByType().get(1);
        assertEquals(TransactionType.UTILITY_PAYMENT, second.getTransactionType());
        assertEquals(1, second.getTransactionCount());
        assertEquals(new BigDecimal("0.00"), second.getTotalCredits());
        assertEquals(new BigDecimal("50.50"), second.getTotalDebits());
        assertEquals(new BigDecimal("-50.50"), second.getNetAmount());
    }

    @Test
    void getStatementSummary_emptyPeriod_returnsZerosAndEmptyBreakdown() {
        BankAccount account = new BankAccount();
        account.setNumber("A1");
        when(accountService.readBankAccount("A1")).thenReturn(account);
        when(transactionRepository.findByAccountNumberAndCreatedAtBetweenOrderByCreatedAtDesc(eq("A1"), any(), any()))
            .thenReturn(Collections.emptyList());

        StatementSummaryResponse summary = transactionService.getStatementSummary("A1", YearMonth.of(2026, 1), null, null);

        assertEquals(0, summary.getTotalTransactionCount());
        assertEquals(new BigDecimal("0.00"), summary.getTotalCredits());
        assertEquals(new BigDecimal("0.00"), summary.getTotalDebits());
        assertEquals(new BigDecimal("0.00"), summary.getNetAmount());
        assertTrue(summary.getTotalsByType().isEmpty());
    }

    @Test
    void getStatementSummary_netNegativePeriod_preservesPositiveDebitMagnitudeAndNegativeNet() {
        BankAccount account = new BankAccount();
        account.setNumber("A1");
        when(accountService.readBankAccount("A1")).thenReturn(account);
        when(transactionRepository.findByAccountNumberAndCreatedAtBetweenOrderByCreatedAtDesc(eq("A1"), any(), any()))
            .thenReturn(List.of(
                TransactionEntity.builder().transactionType(TransactionType.UTILITY_PAYMENT).amount(new BigDecimal("-80.25")).build(),
                TransactionEntity.builder().transactionType(TransactionType.UTILITY_PAYMENT).amount(new BigDecimal("-19.75")).build()
            ));

        StatementSummaryResponse summary = transactionService.getStatementSummary("A1", YearMonth.of(2026, 4), null, null);

        assertEquals(2, summary.getTotalTransactionCount());
        assertEquals(new BigDecimal("0.00"), summary.getTotalCredits());
        assertEquals(new BigDecimal("100.00"), summary.getTotalDebits());
        assertEquals(new BigDecimal("-100.00"), summary.getNetAmount());
    }

    @Test
    void getStatementSummary_leapYearMonth_resolvesInclusiveFebruary29End() {
        BankAccount account = new BankAccount();
        account.setNumber("A1");
        when(accountService.readBankAccount("A1")).thenReturn(account);
        when(transactionRepository.findByAccountNumberAndCreatedAtBetweenOrderByCreatedAtDesc(eq("A1"), any(), any()))
            .thenReturn(Collections.emptyList());

        StatementSummaryResponse summary = transactionService.getStatementSummary("A1", YearMonth.of(2024, 2), null, null);

        assertEquals(LocalDateTime.of(2024, 2, 1, 0, 0, 0), summary.getPeriodStart());
        assertEquals(LocalDateTime.of(2024, 2, 29, 23, 59, 59, 999_999_000), summary.getPeriodEnd());
    }

    @Test
    void getStatementSummary_explicitFromTo_passesExactInclusiveBounds() {
        BankAccount account = new BankAccount();
        account.setNumber("A1");
        when(accountService.readBankAccount("A1")).thenReturn(account);
        LocalDateTime instant = LocalDateTime.of(2026, 3, 15, 10, 0, 0);
        when(transactionRepository.findByAccountNumberAndCreatedAtBetweenOrderByCreatedAtDesc("A1", instant, instant))
            .thenReturn(List.of(
                TransactionEntity.builder().transactionType(TransactionType.FUND_TRANSFER).amount(new BigDecimal("42.00")).createdAt(instant).build()
            ));

        StatementSummaryResponse summary = transactionService.getStatementSummary("A1", null, instant, instant);

        assertEquals(instant, summary.getPeriodStart());
        assertEquals(instant, summary.getPeriodEnd());
        assertEquals(1, summary.getTotalTransactionCount());
        assertEquals(new BigDecimal("42.00"), summary.getTotalCredits());
    }

    @Test
    void getStatementSummary_unknownAccount_throwsEntityNotFoundException() {
        when(accountService.readBankAccount("UNKNOWN")).thenThrow(new EntityNotFoundException());

        assertThrows(EntityNotFoundException.class, () ->
            transactionService.getStatementSummary("UNKNOWN", YearMonth.of(2026, 3), null, null)
        );
        verifyNoInteractions(transactionRepository);
    }

    @Test
    void getStatementSummary_invalidPeriodCombinations_throwInvalidPeriodException() {
        LocalDateTime t1 = LocalDateTime.of(2026, 3, 10, 0, 0);
        LocalDateTime t2 = LocalDateTime.of(2026, 3, 5, 0, 0);

        InvalidPeriodException reversed = assertThrows(InvalidPeriodException.class, () ->
            transactionService.getStatementSummary("A1", null, t1, t2)
        );
        assertEquals(GlobalErrorCode.INVALID_PERIOD, reversed.getCode());

        assertThrows(InvalidPeriodException.class, () ->
            transactionService.getStatementSummary("A1", null, t1, null)
        );
        assertThrows(InvalidPeriodException.class, () ->
            transactionService.getStatementSummary("A1", null, null, t2)
        );
        assertThrows(InvalidPeriodException.class, () ->
            transactionService.getStatementSummary("A1", YearMonth.of(2026, 3), t2, t1)
        );
        verifyNoInteractions(accountService, transactionRepository);
    }
}

