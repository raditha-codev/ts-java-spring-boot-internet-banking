package com.javatodev.finance.controller;

import com.javatodev.finance.exception.GlobalErrorCode;
import com.javatodev.finance.exception.SimpleBankingGlobalException;
import com.javatodev.finance.model.TransactionType;
import com.javatodev.finance.model.dto.response.AccountBalanceAsOfResponse;
import com.javatodev.finance.model.dto.response.StatementSummaryResponse;
import com.javatodev.finance.model.dto.response.TransactionHistoryResponse;
import com.javatodev.finance.service.AccountService;
import com.javatodev.finance.service.TransactionService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Tag(name = "Account Controller", description = "APIs for managing accounts")
@RestController
@RequestMapping(value = "/api/v1/account")
@RequiredArgsConstructor
public class AccountController {

    private final AccountService accountService;
    private final TransactionService transactionService;

    @Operation(summary = "Get Bank Account by Account Number", description = "Retrieve bank account details by account number")
    @GetMapping("/bank-account/{account_number}")
    public ResponseEntity getBankAccount(@PathVariable("account_number") String accountNumber) {
        log.info("Reading account by ID {}", accountNumber);
        return ResponseEntity.ok(accountService.readBankAccount(accountNumber));
    }

    @Operation(summary = "Get Utility Account by Account Name", description = "Retrieve utility account details by account name")
    @GetMapping("/util-account/{account_name}")
    public ResponseEntity getUtilityAccount(@PathVariable("account_name") String providerName) {
        log.info("Reading utitlity account by ID {}", providerName);
        return ResponseEntity.ok(accountService.readUtilityAccount(providerName));
    }

    @Operation(
        summary = "Get Account Balance As Of Timestamp",
        description = "Calculate an account's historical balance as of a given ISO-8601 timestamp (inclusive, normalized to UTC)"
    )
    @GetMapping("/{account_number}/balance")
    public ResponseEntity<AccountBalanceAsOfResponse> getBalanceAsOf(
        @PathVariable("account_number") String accountNumber,
        @RequestParam("asOf") String asOf
    ) {
        LocalDateTime asOfUtc = parseAsOfUtc(asOf);
        log.info("Reading balance for account {} as of {} (UTC)", accountNumber, asOfUtc);
        return ResponseEntity.ok(transactionService.getBalanceAsOf(accountNumber, asOfUtc));
    }

    @Operation(
        summary = "Get Account Transaction History",
        description = "Retrieve paginated transaction history for a bank account, ordered most-recent-first, with optional inclusive date-range and transaction-type filters"
    )
    @GetMapping("/{accountNumber}/transactions")
    public ResponseEntity<TransactionHistoryResponse> getAccountTransactions(
        @PathVariable("accountNumber") String accountNumber,
        @RequestParam(value = "from", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
        @RequestParam(value = "to", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
        @RequestParam(value = "type", required = false) TransactionType type,
        @PageableDefault(size = 20) Pageable pageable
    ) {
        log.info("Reading transaction history for account {}", accountNumber);
        return ResponseEntity.ok(transactionService.getTransactionHistory(accountNumber, from, to, type, pageable));
    }

    @Operation(
        summary = "Get Monthly Statement Summary",
        description = "Retrieve transaction totals and counts grouped by transaction type for an account over a calendar month or inclusive date-time period"
    )
    @GetMapping("/{accountNumber}/statement/summary")
    public ResponseEntity<StatementSummaryResponse> getStatementSummary(
        @PathVariable("accountNumber") String accountNumber,
        @RequestParam(value = "month", required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth month,
        @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
        @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to
    ) {
        log.info("Reading statement summary for account {} (month={}, from={}, to={})", accountNumber, month, from, to);
        return ResponseEntity.ok(transactionService.getStatementSummary(accountNumber, month, from, to));
    }

    private LocalDateTime parseAsOfUtc(String asOf) {
        try {
            return OffsetDateTime.parse(asOf).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            try {
                return LocalDateTime.parse(asOf);
            } catch (DateTimeParseException ex) {
                throw new SimpleBankingGlobalException(
                    GlobalErrorCode.INVALID_REQUEST,
                    "Invalid ISO-8601 timestamp for asOf parameter"
                );
            }
        }
    }

}
