package com.javatodev.finance.service;

import com.javatodev.finance.exception.EntityNotFoundException;
import com.javatodev.finance.exception.GlobalErrorCode;
import com.javatodev.finance.exception.InsufficientFundsException;
import com.javatodev.finance.model.TransactionType;
import com.javatodev.finance.model.dto.BankAccount;
import com.javatodev.finance.model.dto.TransactionHistoryDto;
import com.javatodev.finance.model.dto.UtilityAccount;
import com.javatodev.finance.model.dto.request.FundTransferRequest;
import com.javatodev.finance.model.dto.request.UtilityPaymentRequest;
import com.javatodev.finance.model.dto.response.FundTransferResponse;
import com.javatodev.finance.model.dto.response.UtilityPaymentResponse;
import com.javatodev.finance.model.entity.BankAccountEntity;
import com.javatodev.finance.model.entity.TransactionEntity;
import com.javatodev.finance.repository.BankAccountRepository;
import com.javatodev.finance.repository.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import java.math.BigDecimal;
import java.time.LocalDateTime;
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
    void getTransactionHistory_happyPath_mostRecentFirstAndMapped() {
        BankAccount account = new BankAccount();
        account.setNumber("A1");
        when(accountService.readBankAccount("A1")).thenReturn(account);

        LocalDateTime t1 = LocalDateTime.of(2026, 1, 10, 9, 0);
        LocalDateTime t2 = LocalDateTime.of(2026, 1, 15, 14, 30);
        LocalDateTime t3 = LocalDateTime.of(2026, 1, 20, 18, 45);

        TransactionEntity newest = TransactionEntity.builder()
            .id(3L)
            .amount(new BigDecimal("-50.00"))
            .transactionType(TransactionType.UTILITY_PAYMENT)
            .referenceNumber("UTIL-003")
            .transactionId("tx-3")
            .createdAt(t3)
            .build();
        TransactionEntity middle = TransactionEntity.builder()
            .id(2L)
            .amount(new BigDecimal("120.00"))
            .transactionType(TransactionType.FUND_TRANSFER)
            .referenceNumber("A2")
            .transactionId("tx-2")
            .createdAt(t2)
            .build();
        TransactionEntity oldest = TransactionEntity.builder()
            .id(1L)
            .amount(new BigDecimal("-25.00"))
            .transactionType(TransactionType.FUND_TRANSFER)
            .referenceNumber("A3")
            .transactionId("tx-1")
            .createdAt(t1)
            .build();

        when(transactionRepository.findByAccountNumberOrderByCreatedAtDescIdDesc("A1"))
            .thenReturn(List.of(newest, middle, oldest));

        Page<TransactionHistoryDto> result = transactionService.getTransactionHistory(
            "A1", null, null, null, PageRequest.of(0, 20)
        );

        assertEquals(3, result.getTotalElements());
        assertEquals(List.of(3L, 2L, 1L), result.getContent().stream().map(TransactionHistoryDto::getId).toList());

        TransactionHistoryDto first = result.getContent().get(0);
        assertEquals(new BigDecimal("-50.00"), first.getAmount());
        assertEquals(TransactionType.UTILITY_PAYMENT, first.getType());
        assertEquals("UTIL-003", first.getReferenceNumber());
        assertEquals(t3, first.getTimestamp());
    }

    @Test
    void getTransactionHistory_emptyResult() {
        BankAccount account = new BankAccount();
        account.setNumber("A1");
        when(accountService.readBankAccount("A1")).thenReturn(account);
        when(transactionRepository.findByAccountNumberOrderByCreatedAtDescIdDesc("A1"))
            .thenReturn(List.of());

        Page<TransactionHistoryDto> result = transactionService.getTransactionHistory(
            "A1", null, null, null, PageRequest.of(0, 20)
        );

        assertTrue(result.isEmpty());
        assertEquals(0, result.getTotalElements());
    }

    @Test
    void getTransactionHistory_includesBoundaryTransactions() {
        BankAccount account = new BankAccount();
        account.setNumber("A1");
        when(accountService.readBankAccount("A1")).thenReturn(account);

        LocalDateTime from = LocalDateTime.of(2026, 2, 1, 0, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 2, 28, 23, 59, 59);

        TransactionEntity afterEnd = TransactionEntity.builder()
            .id(5L).amount(BigDecimal.TEN).transactionType(TransactionType.FUND_TRANSFER)
            .referenceNumber("R5").createdAt(to.plusSeconds(1)).build();
        TransactionEntity onEnd = TransactionEntity.builder()
            .id(4L).amount(BigDecimal.TEN).transactionType(TransactionType.FUND_TRANSFER)
            .referenceNumber("R4").createdAt(to).build();
        TransactionEntity inRange = TransactionEntity.builder()
            .id(3L).amount(BigDecimal.TEN).transactionType(TransactionType.FUND_TRANSFER)
            .referenceNumber("R3").createdAt(LocalDateTime.of(2026, 2, 14, 12, 0)).build();
        TransactionEntity onStart = TransactionEntity.builder()
            .id(2L).amount(BigDecimal.TEN).transactionType(TransactionType.FUND_TRANSFER)
            .referenceNumber("R2").createdAt(from).build();
        TransactionEntity beforeStart = TransactionEntity.builder()
            .id(1L).amount(BigDecimal.TEN).transactionType(TransactionType.FUND_TRANSFER)
            .referenceNumber("R1").createdAt(from.minusSeconds(1)).build();

        when(transactionRepository.findByAccountNumberOrderByCreatedAtDescIdDesc("A1"))
            .thenReturn(List.of(afterEnd, onEnd, inRange, onStart, beforeStart));

        Page<TransactionHistoryDto> result = transactionService.getTransactionHistory(
            "A1", from, to, null, PageRequest.of(0, 20)
        );

        assertEquals(3, result.getContent().size());
        assertEquals(List.of(4L, 3L, 2L), result.getContent().stream().map(TransactionHistoryDto::getId).toList());
    }

    @Test
    void getTransactionHistory_filtersByType() {
        BankAccount account = new BankAccount();
        account.setNumber("A1");
        when(accountService.readBankAccount("A1")).thenReturn(account);

        LocalDateTime now = LocalDateTime.of(2026, 3, 1, 10, 0);
        TransactionEntity utilTx = TransactionEntity.builder()
            .id(2L).amount(new BigDecimal("-40.00")).transactionType(TransactionType.UTILITY_PAYMENT)
            .referenceNumber("UTIL-1").createdAt(now).build();
        TransactionEntity transferTx = TransactionEntity.builder()
            .id(1L).amount(new BigDecimal("-100.00")).transactionType(TransactionType.FUND_TRANSFER)
            .referenceNumber("A2").createdAt(now.minusHours(1)).build();

        when(transactionRepository.findByAccountNumberOrderByCreatedAtDescIdDesc("A1"))
            .thenReturn(List.of(utilTx, transferTx));

        Page<TransactionHistoryDto> result = transactionService.getTransactionHistory(
            "A1", null, null, TransactionType.UTILITY_PAYMENT, PageRequest.of(0, 20)
        );

        assertEquals(1, result.getTotalElements());
        assertEquals(2L, result.getContent().get(0).getId());
        assertEquals(TransactionType.UTILITY_PAYMENT, result.getContent().get(0).getType());
    }

    @Test
    void getTransactionHistory_paginatesResultsAndHandlesOutOfRangePage() {
        BankAccount account = new BankAccount();
        account.setNumber("A1");
        when(accountService.readBankAccount("A1")).thenReturn(account);

        LocalDateTime base = LocalDateTime.of(2026, 3, 10, 12, 0);
        List<TransactionEntity> txs = List.of(
            TransactionEntity.builder().id(3L).amount(BigDecimal.ONE).transactionType(TransactionType.FUND_TRANSFER)
                .referenceNumber("R3").createdAt(base).build(),
            TransactionEntity.builder().id(2L).amount(BigDecimal.ONE).transactionType(TransactionType.FUND_TRANSFER)
                .referenceNumber("R2").createdAt(base.minusHours(1)).build(),
            TransactionEntity.builder().id(1L).amount(BigDecimal.ONE).transactionType(TransactionType.FUND_TRANSFER)
                .referenceNumber("R1").createdAt(base.minusHours(2)).build()
        );
        when(transactionRepository.findByAccountNumberOrderByCreatedAtDescIdDesc("A1")).thenReturn(txs);

        Page<TransactionHistoryDto> page0 = transactionService.getTransactionHistory(
            "A1", null, null, null, PageRequest.of(0, 2)
        );
        assertEquals(3, page0.getTotalElements());
        assertEquals(2, page0.getTotalPages());
        assertEquals(List.of(3L, 2L), page0.getContent().stream().map(TransactionHistoryDto::getId).toList());

        Page<TransactionHistoryDto> page1 = transactionService.getTransactionHistory(
            "A1", null, null, null, PageRequest.of(1, 2)
        );
        assertEquals(List.of(1L), page1.getContent().stream().map(TransactionHistoryDto::getId).toList());

        Page<TransactionHistoryDto> outOfRange = transactionService.getTransactionHistory(
            "A1", null, null, null, PageRequest.of(5, 2)
        );
        assertTrue(outOfRange.getContent().isEmpty());
        assertEquals(3, outOfRange.getTotalElements());
    }

    @Test
    void getTransactionHistory_unknownAccount_throwsEntityNotFound() {
        when(accountService.readBankAccount("UNKNOWN")).thenThrow(new EntityNotFoundException());

        assertThrows(
            EntityNotFoundException.class,
            () -> transactionService.getTransactionHistory("UNKNOWN", null, null, null, PageRequest.of(0, 20))
        );
        verify(transactionRepository, never()).findByAccountNumberOrderByCreatedAtDescIdDesc(anyString());
    }
}

