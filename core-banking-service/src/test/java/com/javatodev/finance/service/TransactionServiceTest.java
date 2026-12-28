package com.javatodev.finance.service;

import com.javatodev.finance.exception.EntityNotFoundException;
import com.javatodev.finance.exception.GlobalErrorCode;
import com.javatodev.finance.exception.InsufficientFundsException;
import com.javatodev.finance.exception.SimpleBankingGlobalException;
import com.javatodev.finance.model.TransactionType;
import com.javatodev.finance.model.dto.BankAccount;
import com.javatodev.finance.model.dto.UtilityAccount;
import com.javatodev.finance.model.dto.request.FundTransferRequest;
import com.javatodev.finance.model.dto.request.UtilityPaymentRequest;
import com.javatodev.finance.model.dto.response.FundTransferResponse;
import com.javatodev.finance.model.dto.response.TransactionHistoryResponse;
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
}

