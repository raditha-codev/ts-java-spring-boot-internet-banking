# Technical Design: Monthly Statement Summary

## Existing Symbols & Patterns

| Layer | Existing Symbol | Pattern to Match |
|---|---|---|
| Controller | `AccountController` (`@RequestMapping("/api/v1/account")`) | `@RestController`, `@RequiredArgsConstructor`, `@Tag`, `@Operation`, `@GetMapping`, `@PathVariable`, `ResponseEntity.ok(...)` |
| Service | `TransactionService` (`@Service @Transactional`) | Constructor injection via `@RequiredArgsConstructor`, account lookup via `AccountService.readBankAccount(accountNumber)` |
| Repository | `TransactionRepository` (`JpaRepository<TransactionEntity, Long>`) | Spring Data JPA derived queries |
| Entity | `TransactionEntity` (`@Table(name = "banking_core_transaction")`) | Lombok `@Getter`/`@Setter`/`@Builder` + JPA constructors |
| DTO | `model/dto/response/FundTransferResponse` | Lombok `@Builder`, `@Getter`, `@Setter` (plus `@NoArgsConstructor`, `@AllArgsConstructor` for Jackson deserialization) |
| Exceptions | `SimpleBankingGlobalException`, `EntityNotFoundException`, `GlobalErrorCode`, `GlobalExceptionHandler` | Domain exceptions extend `SimpleBankingGlobalException` with a `GlobalErrorCode` constant |
| Migrations | `src/main/resources/db/migration/V1.0.<timestamp>__<desc>.sql` | Additive Flyway SQL migrations compatible with MySQL 8 and H2 `MODE=MySQL` |

## Schema Change (Flyway Migration)

`banking_core_transaction` (created by `V1.0.20210429210839__create_transaction_table.sql`) currently has no timestamp column. We add an **additive** migration without modifying any applied migration:

- **File**: `src/main/resources/db/migration/V1.0.20261228093000__add_transaction_created_at.sql`
- **Changes**:
  - `ALTER TABLE banking_core_transaction ADD COLUMN created_at TIMESTAMP(6) NULL DEFAULT NULL;`
  - `CREATE INDEX idx_banking_core_transaction_account_created_at ON banking_core_transaction (account_id, created_at);`
- **Rationale**: `TIMESTAMP(6)` preserves microsecond precision in both MySQL 8 and H2 `MODE=MySQL`, avoids nanosecond round-up into the next month on `23:59:59.999999`, and validates cleanly under `spring.jpa.hibernate.ddl-auto=validate` (`application-local.yml`). Leaving `created_at` nullable with `DEFAULT NULL` ensures pre-migration rows without a recorded timestamp are not misattributed to the upgrade month, while new rows are stamped by `@PrePersist`.

## Entity Updates (`TransactionEntity`)

1. Add `@NoArgsConstructor` and `@AllArgsConstructor` — previously `TransactionEntity` had only `@Builder`, which suppresses the JPA-required no-arg constructor and causes Hibernate instantiation failures on reads.
2. Change `account` mapping from `@OneToOne(cascade = CascadeType.ALL)` to `@ManyToOne` (`@JoinColumn(name = "account_id", referencedColumnName = "id")`), matching `BankAccountEntity.user` and the non-unique `account_id` foreign key index on `banking_core_transaction` so an account can hold multiple transactions cleanly.
3. Add `@Column(name = "created_at") private LocalDateTime createdAt;` with a `@PrePersist` hook that defaults `createdAt = LocalDateTime.now()` when null, keeping existing write paths (`fundTransfer`, `utilPayment`) working without breaking callers while allowing explicit timestamps in persistence tests.

## DTOs (`com.javatodev.finance.model.dto.response`)

- **`TransactionTypeSummary`**:
  - `TransactionType transactionType`
  - `long transactionCount`
  - `BigDecimal totalCredits`
  - `BigDecimal totalDebits`
  - `BigDecimal netAmount`
- **`StatementSummaryResponse`**:
  - `String accountNumber`
  - `LocalDateTime periodStart`
  - `LocalDateTime periodEnd`
  - `long totalTransactionCount`
  - `BigDecimal totalCredits`
  - `BigDecimal totalDebits`
  - `BigDecimal netAmount`
  - `List<TransactionTypeSummary> totalsByType`

## Exception Handling

- Add `GlobalErrorCode.INVALID_PERIOD = "BANKING-CORE-SERVICE-1002"`.
- Add `InvalidPeriodException extends SimpleBankingGlobalException` so `GlobalExceptionHandler` automatically maps invalid period requests to `400 Bad Request` with `ErrorResponse`.

## Repository (`TransactionRepository`)

```java
List<TransactionEntity> findByAccountNumberAndCreatedAtBetweenOrderByCreatedAtDesc(
    String accountNumber, LocalDateTime from, LocalDateTime to
);
```

Spring Data JPA translates `Between` to SQL `created_at BETWEEN ? AND ?`, which is **inclusive** on both `from` and `to`. Ordering by `createdAt DESC` aligns with the repository's most-recent-first convention.

## Service Aggregation (`TransactionService`)

Add `StatementSummaryResponse getStatementSummary(String accountNumber, YearMonth month, LocalDateTime from, LocalDateTime to)`:

1. Resolve and validate `[periodStart, periodEnd]`:
   - Reject `month != null && (from != null || to != null)`, partial `from`/`to`, or `from.isAfter(to)` with `InvalidPeriodException`.
   - For `month != null` (or default `YearMonth.now()`): `periodStart = target.atDay(1).atStartOfDay()`, `periodEnd = target.atEndOfMonth().atTime(23, 59, 59, 999_999_000)`.
2. Verify account exists via `accountService.readBankAccount(accountNumber)` (throws `EntityNotFoundException` if unknown).
3. Fetch matching rows via `transactionRepository.findByAccountNumberAndCreatedAtBetweenOrderByCreatedAtDesc(accountNumber, periodStart, periodEnd)`.
4. Aggregate by `TransactionType`:
   - Partition each row's `amount`: positive -> `totalCredits`, negative -> `totalDebits += amount.abs()`.
   - Compute `netAmount = totalCredits.subtract(totalDebits)` and normalize all monetary fields to scale 2 (`setScale(2, RoundingMode.HALF_UP)`).
   - Sort `totalsByType` by `Comparator.comparing(s -> s.getTransactionType().name())`.
   - Sum across groups for `totalTransactionCount`, `totalCredits`, `totalDebits`, `netAmount` (all `0.00` / `0` / `[]` when empty).

## Controller (`AccountController`)

Inject `TransactionService` into `AccountController` (constructor injection via `@RequiredArgsConstructor`) and expose:

```java
@Operation(
    summary = "Get Monthly Statement Summary",
    description = "Retrieve transaction totals and counts grouped by transaction type for an account over a month or inclusive date-time period"
)
@GetMapping("/{accountNumber}/statement/summary")
public ResponseEntity<StatementSummaryResponse> getStatementSummary(
    @PathVariable("accountNumber") String accountNumber,
    @RequestParam(value = "month", required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth month,
    @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
    @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to
)
```

## Verification Plan

1. **Unit tests (`TransactionServiceTest`)**: Constructor-wired Mockito tests covering happy-path multi-type aggregation, debit/credit sign handling (including net-negative period), empty period, `month` resolution (including leap-year/28-day/31-day end-of-month), explicit `from`/`to` passthrough, unknown account (`EntityNotFoundException`), invalid period combinations (`InvalidPeriodException`), and deterministic `totalsByType` ordering.
2. **H2 persistence & HTTP integration test (`StatementSummaryIntegrationTest`)**: `@SpringBootTest(webEnvironment = RANDOM_PORT)` with `@ActiveProfiles("local")` running real Flyway migrations against H2 (`ddl-auto: validate`), seeding transactions across accounts and boundary timestamps, and asserting SQL/JPA boundary inclusion (`== from`, `== to`), exclusion (`from - 1s`, `to + 1s`), account isolation, aggregation accuracy, empty period, unknown account, and invalid period responses end-to-end.
