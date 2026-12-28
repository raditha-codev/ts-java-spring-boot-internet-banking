# Technical Design: Account Statement & Transaction History

## Schema & Migration

Uses the additive Flyway migration `V1.0.20261228093000__add_transaction_created_at.sql` (detailed in the Monthly Statement Summary section below), which adds `created_at TIMESTAMP(6) NULL DEFAULT NULL` and composite index `idx_banking_core_transaction_account_created_at (account_id, created_at)` to `banking_core_transaction`.

## Entity Changes (`TransactionEntity`)

`model/entity/TransactionEntity.java` includes:

1. `@NoArgsConstructor` and `@AllArgsConstructor` alongside `@Builder` so Hibernate can instantiate `TransactionEntity` on read queries.
2. `@ManyToOne(fetch = FetchType.LAZY)` on `account` (matching `BankAccountEntity.user`).
3. `@Column(name = "created_at") private LocalDateTime createdAt;` with `@PrePersist` defaulting `createdAt` to `LocalDateTime.now()` when unset.

## DTOs (`model/dto/response/`)

Match existing response DTOs (`FundTransferResponse`, `UtilityPaymentResponse`) using Lombok `@Getter`, `@Setter`, `@Builder`, `@NoArgsConstructor`, `@AllArgsConstructor`:

- `TransactionHistoryItem`: `id`, `transactionId`, `transactionType`, `amount`, `referenceNumber`, `createdAt`.
- `TransactionHistoryResponse`: `accountNumber`, `transactions` (`List<TransactionHistoryItem>`), `page`, `size`, `totalElements`, `totalPages`.

## Repository (`TransactionRepository`)

Extend `JpaRepository<TransactionEntity, Long>` with a single JPQL `@Query` method that enforces inclusive bounds, optional filters, and deterministic most-recent-first ordering in the database:

```java
@Query("""
    SELECT t FROM TransactionEntity t
    WHERE t.account.number = :accountNumber
      AND (:from IS NULL OR t.createdAt >= :from)
      AND (:to IS NULL OR t.createdAt <= :to)
      AND (:type IS NULL OR t.transactionType = :type)
    ORDER BY t.createdAt DESC, t.id DESC
    """)
Page<TransactionEntity> findTransactionHistory(
    @Param("accountNumber") String accountNumber,
    @Param("from") LocalDateTime from,
    @Param("to") LocalDateTime to,
    @Param("type") TransactionType type,
    Pageable pageable
);
```

- Using `>=` and `<=` guarantees inclusive boundary semantics on both ends.
- Explicit `ORDER BY t.createdAt DESC, t.id DESC` guarantees most-recent-first ordering with deterministic tie-breaking on identical timestamps.

## Service (`TransactionService`)

Add `getTransactionHistory(String accountNumber, LocalDateTime from, LocalDateTime to, TransactionType type, Pageable pageable)`:

1. Validate `from`/`to`: if both are non-null and `from.isAfter(to)`, throw `SimpleBankingGlobalException` with `GlobalErrorCode.INVALID_DATE_RANGE`.
2. Verify account existence via `bankAccountRepository.findByNumber(accountNumber).orElseThrow(EntityNotFoundException::new)`.
3. Normalize pagination (`PageRequest.of(pageable.getPageNumber(), pageable.getPageSize())` without client-supplied sort) so the repository's `ORDER BY t.createdAt DESC, t.id DESC` is always authoritative.
4. Query `transactionRepository.findTransactionHistory(...)` and map each `TransactionEntity` to `TransactionHistoryItem`, returning `TransactionHistoryResponse`.

## Controller (`AccountController`)

Add the read endpoint to `AccountController` (`@RequestMapping("/api/v1/account")`), injecting `TransactionService` via existing `@RequiredArgsConstructor`:

- `@Operation` + `@GetMapping("/{accountNumber}/transactions")`
- Parameters: `@PathVariable("accountNumber") String accountNumber`, optional `@RequestParam` `from` and `to` (`@DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)`), optional `@RequestParam` `type`, and `@PageableDefault(size = 20) Pageable pageable`.
- Returns `ResponseEntity.ok(transactionService.getTransactionHistory(...))`.

## Verification Plan

1. **Unit tests (`TransactionServiceTest`)**: Follow the existing JUnit 5 + Mockito constructor-wired pattern; test happy path, empty result, filter forwarding, pagination metadata mapping, unknown account (`EntityNotFoundException`), and invalid range (`from > to`).
2. **H2 persistence & HTTP integration test (`TransactionHistoryIntegrationTest`)**: `@SpringBootTest(webEnvironment = RANDOM_PORT)` + `@ActiveProfiles("local")` running against real Flyway migrations and `hibernate.ddl-auto: validate`, asserting:
   - Most-recent-first ordering (including same-timestamp tie-breaking)
   - Exact inclusive `from` and `to` boundary inclusion and strict out-of-range exclusion
   - Open-ended `from`-only and `to`-only filtering
   - `TransactionType` filtering (`FUND_TRANSFER`, `UTILITY_PAYMENT`)
   - Pagination (`page`, `size`, `totalElements`, `totalPages`)
   - Empty result for an existing account with no matching transactions
   - Unknown account and invalid date range error responses
   - Account isolation (transactions on other accounts excluded)

---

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
