package com.javatodev.finance.service;

import com.javatodev.finance.exception.EntityNotFoundException;
import com.javatodev.finance.exception.GlobalErrorCode;
import com.javatodev.finance.exception.InsufficientFundsException;
import com.javatodev.finance.exception.InvalidStatementRequestException;
import com.javatodev.finance.model.TransactionType;
import com.javatodev.finance.model.dto.BankAccount;
import com.javatodev.finance.model.dto.UtilityAccount;
import com.javatodev.finance.model.dto.request.FundTransferRequest;
import com.javatodev.finance.model.dto.request.UtilityPaymentRequest;
import com.javatodev.finance.model.dto.response.FundTransferResponse;
import com.javatodev.finance.model.dto.response.StatementExportResponse;
import com.javatodev.finance.model.dto.response.UtilityPaymentResponse;
import com.javatodev.finance.model.entity.BankAccountEntity;
import com.javatodev.finance.model.entity.TransactionEntity;
import com.javatodev.finance.repository.BankAccountRepository;
import com.javatodev.finance.repository.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import java.math.BigDecimal;
import java.time.Instant;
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
        Instant newer = Instant.parse("2026-01-20T10:00:00Z");
        Instant older = Instant.parse("2026-01-05T09:00:00Z");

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
        when(transactionRepository.findStatementTransactions("A1", from, to)).thenReturn(List.of(txNewer, txOlder));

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
        Instant ts = Instant.parse("2026-01-15T12:00:00Z");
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
}

