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
import com.javatodev.finance.model.dto.response.StatementExportEntry;
import com.javatodev.finance.model.dto.response.StatementExportResponse;
import com.javatodev.finance.model.dto.response.StatementSummaryResponse;
import com.javatodev.finance.model.dto.response.TransactionHistoryItem;
import com.javatodev.finance.model.dto.response.TransactionHistoryResponse;
import com.javatodev.finance.model.dto.response.TransactionTypeSummary;
import com.javatodev.finance.model.dto.response.UtilityPaymentResponse;
import com.javatodev.finance.model.entity.BankAccountEntity;
import com.javatodev.finance.model.entity.TransactionEntity;
import com.javatodev.finance.repository.BankAccountRepository;
import com.javatodev.finance.repository.TransactionRepository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;

@Service
@Transactional
@RequiredArgsConstructor
public class TransactionService {

    private final AccountService accountService;
    private final BankAccountRepository bankAccountRepository;
    private final TransactionRepository transactionRepository;

    public FundTransferResponse fundTransfer(FundTransferRequest fundTransferRequest) {

        BankAccount fromBankAccount = accountService.readBankAccount(fundTransferRequest.getFromAccount());
        BankAccount toBankAccount = accountService.readBankAccount(fundTransferRequest.getToAccount());

        //validating account balances
        validateBalance(fromBankAccount, fundTransferRequest.getAmount());

        String transactionId = internalFundTransfer(fromBankAccount, toBankAccount, fundTransferRequest.getAmount());
        return FundTransferResponse.builder().message("Transaction successfully completed").transactionId(transactionId).build();

    }

    public UtilityPaymentResponse utilPayment(UtilityPaymentRequest utilityPaymentRequest) {

        String transactionId = UUID.randomUUID().toString();

        BankAccount fromBankAccount = accountService.readBankAccount(utilityPaymentRequest.getAccount());

        //validating account balances
        validateBalance(fromBankAccount, utilityPaymentRequest.getAmount());

        UtilityAccount utilityAccount = accountService.readUtilityAccount(utilityPaymentRequest.getProviderId());

        BankAccountEntity fromAccount = bankAccountRepository.findByNumber(fromBankAccount.getNumber()).get();

        //we can call third party API to process UTIL payment from payment provider from here.

        fromAccount.setActualBalance(fromAccount.getActualBalance().subtract(utilityPaymentRequest.getAmount()));
        fromAccount.setAvailableBalance(fromAccount.getActualBalance().subtract(utilityPaymentRequest.getAmount()));

        transactionRepository.save(TransactionEntity.builder().transactionType(TransactionType.UTILITY_PAYMENT)
            .account(fromAccount)
            .transactionId(transactionId)
            .referenceNumber(utilityPaymentRequest.getReferenceNumber())
            .amount(utilityPaymentRequest.getAmount().negate())
            .createdAt(LocalDateTime.now(ZoneOffset.UTC)).build());

        return UtilityPaymentResponse.builder().message("Utility payment successfully completed")
            .transactionId(transactionId).build();

    }

    private void validateBalance(BankAccount bankAccount, BigDecimal amount) {
        if (bankAccount.getActualBalance().compareTo(BigDecimal.ZERO) < 0 || bankAccount.getActualBalance().compareTo(amount) < 0) {
            throw new InsufficientFundsException("Insufficient funds in the account " + bankAccount.getNumber(), GlobalErrorCode.INSUFFICIENT_FUNDS);
        }
    }

    public String internalFundTransfer(BankAccount fromBankAccount, BankAccount toBankAccount, BigDecimal amount) {

        String transactionId = UUID.randomUUID().toString();
        LocalDateTime transactionTime = LocalDateTime.now(ZoneOffset.UTC);

        BankAccountEntity fromBankAccountEntity = bankAccountRepository.findByNumber(fromBankAccount.getNumber()).orElseThrow(EntityNotFoundException::new);
        BankAccountEntity toBankAccountEntity = bankAccountRepository.findByNumber(toBankAccount.getNumber()).orElseThrow(EntityNotFoundException::new);

        fromBankAccountEntity.setActualBalance(fromBankAccountEntity.getActualBalance().subtract(amount));
        fromBankAccountEntity.setAvailableBalance(fromBankAccountEntity.getActualBalance().subtract(amount));
        bankAccountRepository.save(fromBankAccountEntity);

        transactionRepository.save(TransactionEntity.builder().transactionType(TransactionType.FUND_TRANSFER)
            .referenceNumber(toBankAccountEntity.getNumber())
            .transactionId(transactionId)
            .account(fromBankAccountEntity)
            .amount(amount.negate())
            .createdAt(transactionTime).build());

        toBankAccountEntity.setActualBalance(toBankAccountEntity.getActualBalance().add(amount));
        toBankAccountEntity.setAvailableBalance(toBankAccountEntity.getActualBalance().add(amount));
        bankAccountRepository.save(toBankAccountEntity);

        transactionRepository.save(TransactionEntity.builder().transactionType(TransactionType.FUND_TRANSFER)
            .referenceNumber(toBankAccountEntity.getNumber())
            .transactionId(transactionId)
            .account(toBankAccountEntity)
            .amount(amount)
            .createdAt(transactionTime).build());

        return transactionId;

    }

    public StatementExportResponse exportStatement(String accountNumber, Instant from, Instant to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new InvalidStatementRequestException("Query parameter 'from' must not be after 'to'.");
        }

        bankAccountRepository.findByNumber(accountNumber)
            .orElseThrow(() -> new EntityNotFoundException("Bank account not found: " + accountNumber));

        LocalDateTime fromUtc = from != null ? LocalDateTime.ofInstant(from, ZoneOffset.UTC) : null;
        LocalDateTime toUtc = to != null ? LocalDateTime.ofInstant(to, ZoneOffset.UTC) : null;

        List<StatementExportEntry> entries = transactionRepository
            .findStatementTransactions(accountNumber, fromUtc, toUtc)
            .stream()
            .map(this::toExportEntry)
            .toList();

        return StatementExportResponse.builder()
            .accountNumber(accountNumber)
            .from(from)
            .to(to)
            .exportedAt(Instant.now())
            .totalTransactions(entries.size())
            .entries(entries)
            .build();
    }

    public String exportStatementCsv(String accountNumber, Instant from, Instant to) {
        return StatementCsvSerializer.toCsv(exportStatement(accountNumber, from, to));
    }

    private StatementExportEntry toExportEntry(TransactionEntity entity) {
        return StatementExportEntry.builder()
            .transactionId(entity.getTransactionId())
            .transactionType(entity.getTransactionType())
            .amount(entity.getAmount())
            .referenceNumber(entity.getReferenceNumber())
            .createdAt(entity.getCreatedAt() != null ? entity.getCreatedAt().toInstant(ZoneOffset.UTC) : null)
            .build();
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AccountBalanceAsOfResponse getBalanceAsOf(String accountNumber, LocalDateTime asOf) {
        if (asOf == null) {
            throw new IllegalArgumentException("asOf timestamp must not be null");
        }

        BankAccountEntity account = bankAccountRepository.findByNumber(accountNumber)
            .orElseThrow(EntityNotFoundException::new);

        List<TransactionEntity> transactionsAfterAsOf =
            transactionRepository.findByAccountNumberAndCreatedAtAfterOrderByCreatedAtDescIdDesc(accountNumber, asOf);

        BigDecimal netDeltaAfterAsOf = transactionsAfterAsOf.stream()
            .map(TransactionEntity::getAmount)
            .filter(Objects::nonNull)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal currentBalance = account.getActualBalance() != null ? account.getActualBalance() : BigDecimal.ZERO;
        BigDecimal balanceAsOf = currentBalance.subtract(netDeltaAfterAsOf);

        return AccountBalanceAsOfResponse.builder()
            .accountNumber(account.getNumber())
            .asOf(asOf)
            .balanceAsOf(balanceAsOf)
            .currentBalance(currentBalance)
            .reversedTransactionCount(transactionsAfterAsOf.size())
            .build();
    }
    public TransactionHistoryResponse getTransactionHistory(
        String accountNumber,
        LocalDateTime from,
        LocalDateTime to,
        TransactionType type,
        Pageable pageable
    ) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new SimpleBankingGlobalException(
                GlobalErrorCode.INVALID_DATE_RANGE,
                "Parameter 'from' must not be after 'to'"
            );
        }

        bankAccountRepository.findByNumber(accountNumber)
            .orElseThrow(EntityNotFoundException::new);

        Pageable unsortedPageable = (pageable == null || pageable.isUnpaged())
            ? PageRequest.of(0, 20)
            : PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());

        Page<TransactionEntity> transactionPage = transactionRepository.findTransactionHistory(
            accountNumber, from, to, type, unsortedPageable
        );

        List<TransactionHistoryItem> items = transactionPage.getContent().stream()
            .map(this::toHistoryItem)
            .toList();

        return TransactionHistoryResponse.builder()
            .accountNumber(accountNumber)
            .transactions(items)
            .page(transactionPage.getNumber())
            .size(transactionPage.getSize())
            .totalElements(transactionPage.getTotalElements())
            .totalPages(transactionPage.getTotalPages())
            .build();
    }

    private TransactionHistoryItem toHistoryItem(TransactionEntity entity) {
        return TransactionHistoryItem.builder()
            .id(entity.getId())
            .transactionId(entity.getTransactionId())
            .transactionType(entity.getTransactionType())
            .amount(entity.getAmount())
            .referenceNumber(entity.getReferenceNumber())
            .createdAt(entity.getCreatedAt())
            .build();
    }
    public StatementSummaryResponse getStatementSummary(
        String accountNumber,
        YearMonth month,
        LocalDateTime from,
        LocalDateTime to
    ) {
        LocalDateTime[] period = resolvePeriod(month, from, to);
        LocalDateTime periodStart = period[0];
        LocalDateTime periodEnd = period[1];

        accountService.readBankAccount(accountNumber);

        List<TransactionEntity> transactions = transactionRepository
            .findByAccountNumberAndCreatedAtBetweenOrderByCreatedAtDesc(accountNumber, periodStart, periodEnd);

        Map<TransactionType, List<TransactionEntity>> grouped = transactions.stream()
            .filter(tx -> tx.getTransactionType() != null)
            .collect(Collectors.groupingBy(TransactionEntity::getTransactionType));

        List<TransactionTypeSummary> totalsByType = grouped.entrySet().stream()
            .sorted(Comparator.comparing(entry -> entry.getKey().name()))
            .map(entry -> buildTypeSummary(entry.getKey(), entry.getValue()))
            .toList();

        BigDecimal totalCredits = totalsByType.stream()
            .map(TransactionTypeSummary::getTotalCredits)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalDebits = totalsByType.stream()
            .map(TransactionTypeSummary::getTotalDebits)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        long totalCount = totalsByType.stream()
            .mapToLong(TransactionTypeSummary::getTransactionCount)
            .sum();

        return StatementSummaryResponse.builder()
            .accountNumber(accountNumber)
            .periodStart(periodStart)
            .periodEnd(periodEnd)
            .totalTransactionCount(totalCount)
            .totalCredits(scaleMoney(totalCredits))
            .totalDebits(scaleMoney(totalDebits))
            .netAmount(scaleMoney(totalCredits.subtract(totalDebits)))
            .totalsByType(totalsByType)
            .build();
    }

    private LocalDateTime[] resolvePeriod(YearMonth month, LocalDateTime from, LocalDateTime to) {
        boolean hasMonth = month != null;
        boolean hasFrom = from != null;
        boolean hasTo = to != null;

        if (hasMonth && (hasFrom || hasTo)) {
            throw new InvalidPeriodException("Specify either 'month' or 'from' and 'to', not both.");
        }
        if (hasFrom != hasTo) {
            throw new InvalidPeriodException("Both 'from' and 'to' must be provided together.");
        }
        if (hasFrom) {
            if (from.isAfter(to)) {
                throw new InvalidPeriodException("'from' must not be after 'to'.");
            }
            return new LocalDateTime[] {from, to};
        }

        YearMonth targetMonth = hasMonth ? month : YearMonth.now(ZoneOffset.UTC);
        LocalDateTime start = targetMonth.atDay(1).atStartOfDay();
        LocalDateTime end = targetMonth.atEndOfMonth().atTime(23, 59, 59, 999_999_000);
        return new LocalDateTime[] {start, end};
    }

    private TransactionTypeSummary buildTypeSummary(TransactionType type, List<TransactionEntity> entities) {
        BigDecimal credits = BigDecimal.ZERO;
        BigDecimal debits = BigDecimal.ZERO;

        for (TransactionEntity entity : entities) {
            BigDecimal amount = entity.getAmount() != null ? entity.getAmount() : BigDecimal.ZERO;
            if (amount.signum() > 0) {
                credits = credits.add(amount);
            } else if (amount.signum() < 0) {
                debits = debits.add(amount.abs());
            }
        }

        BigDecimal scaledCredits = scaleMoney(credits);
        BigDecimal scaledDebits = scaleMoney(debits);

        return TransactionTypeSummary.builder()
            .transactionType(type)
            .transactionCount(entities.size())
            .totalCredits(scaledCredits)
            .totalDebits(scaledDebits)
            .netAmount(scaleMoney(scaledCredits.subtract(scaledDebits)))
            .build();
    }

    private BigDecimal scaleMoney(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

}
