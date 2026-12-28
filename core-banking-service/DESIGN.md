# Technical Design: Core Banking Account Statements & Balances

---

## Feature 0: Balance-as-of-Date Query

### 1. Overview

This design extends `core-banking-service` to support `GET /api/v1/account/{account_number}/balance?asOf=<ISO-8601-datetime>` while strictly following existing module patterns (Lombok `@RequiredArgsConstructor`, `@Builder`, Spring Data JPA, Flyway additive migrations, `@Operation`/`@Tag` OpenAPI annotations, and `EntityNotFoundException`).

## 2. Schema Change (Additive Flyway Migration)

The existing `banking_core_transaction` table (`V1.0.20210429210839__create_transaction_table.sql`) has no timestamp column. Per Flyway conventions, applied migrations are never edited; instead, a new additive migration is added:

- **File:** `src/main/resources/db/migration/V1.0.20261228093000__add_transaction_created_at.sql`
- **DDL:**
  ```sql
  ALTER TABLE `banking_core_transaction`
      ADD COLUMN `created_at` timestamp(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6);

  CREATE INDEX `idx_banking_core_transaction_account_created_at`
      ON `banking_core_transaction` (`account_id`, `created_at`);
  ```
- **Rationale:**
  - `timestamp(6)` preserves microsecond precision in both MySQL 8 and H2 (`MODE=MySQL`).
  - `NOT NULL DEFAULT CURRENT_TIMESTAMP(6)` backfills any existing rows safely without breaking prior migrations.
  - The composite index `(account_id, created_at)` supports efficient range scans for `account_id = ? AND created_at > ? ORDER BY created_at DESC`.

## 3. Entity Updates (`TransactionEntity`)

Inspecting `TransactionEntity` revealed two pre-existing JPA read divergences that must be fixed alongside adding `createdAt`:

1. **Missing no-arg constructor:** `TransactionEntity` had `@Builder` without `@NoArgsConstructor` / `@AllArgsConstructor`, which prevents Hibernate from hydrating entities on JPA reads. Adding `@NoArgsConstructor` and `@AllArgsConstructor` resolves this while preserving `@Builder`.
2. **Incorrect relationship cardinality:** `account` was mapped with `@OneToOne(cascade = CascadeType.ALL)`. Multiple transactions belong to a single `BankAccountEntity` (`banking_core_transaction.account_id` is a non-unique FK), and `CascadeType.ALL` on a child-to-parent link is unsafe. Changing this to `@ManyToOne(fetch = FetchType.LAZY)` with `@JoinColumn(name = "account_id", referencedColumnName = "id")` matches `BankAccountEntity.user` and the database schema.
3. **Timestamp field:** Add `@Column(name = "created_at", nullable = false) private Instant createdAt;` with a `@PrePersist` fallback (`Instant.now()` when unset). Existing write paths in `TransactionService` (`utilPayment` and `internalFundTransfer`) also populate `.createdAt(Instant.now())` explicitly when constructing `TransactionEntity`, avoiding local-timezone DST gap shifts.

## 4. DTO (`AccountBalanceAsOfResponse`)

- **File:** `src/main/java/com/javatodev/finance/model/dto/response/AccountBalanceAsOfResponse.java`
- **Style:** Matches `FundTransferResponse` and `UtilityPaymentResponse` (`@Builder`, `@Getter`, `@Setter`, plus `@NoArgsConstructor` / `@AllArgsConstructor` for Jackson deserialization).
- **Fields:**
  - `String accountNumber`
  - `LocalDateTime asOf`
  - `BigDecimal balanceAsOf`
  - `BigDecimal currentBalance`
  - `int reversedTransactionCount`

## 5. Repository (`TransactionRepository`)

Add a derived Spring Data JPA query method:

```java
List<TransactionEntity> findByAccountNumberAndCreatedAtAfterOrderByCreatedAtDescIdDesc(
    String accountNumber,
    LocalDateTime asOf
);
```

- `After` translates to strict `>` (`created_at > :asOf`), guaranteeing that transactions at the exact `asOf` timestamp are **not** returned and therefore remain **included** in the historical balance.
- `OrderByCreatedAtDescIdDesc` enforces deterministic most-recent-first ordering even when two transactions share the same timestamp.

## 6. Service (`TransactionService`)

Add `getBalanceAsOf(String accountNumber, LocalDateTime asOf)` on `TransactionService`, annotated with `@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)` so the account balance lookup and post-`asOf` transaction query read from a consistent database snapshot:

1. Validate `asOf != null` (throw `IllegalArgumentException` if null).
2. Look up the account via `bankAccountRepository.findByNumber(accountNumber).orElseThrow(EntityNotFoundException::new)`.
3. Query `transactionRepository.findByAccountNumberAndCreatedAtAfterOrderByCreatedAtDescIdDesc(accountNumber, asOf)`.
4. Sum non-null `tx.getAmount()` values across the returned list using `BigDecimal.ZERO` as the identity.
5. Compute `balanceAsOf = currentBalance.subtract(netDeltaAfterAsOf)`.
6. Return `AccountBalanceAsOfResponse` populated with `accountNumber`, `asOf`, `balanceAsOf`, `currentBalance`, and `reversedTransactionCount = transactionsAfterAsOf.size()`.

## 7. Controller (`AccountController`)

Inject `TransactionService` into `AccountController` (via existing `@RequiredArgsConstructor`) and expose:

```java
@Operation(
    summary = "Get Account Balance As Of Timestamp",
    description = "Calculate an account's historical balance as of a given ISO-8601 timestamp (inclusive)"
)
@GetMapping("/{account_number}/balance")
public ResponseEntity<AccountBalanceAsOfResponse> getBalanceAsOf(
    @PathVariable("account_number") String accountNumber,
    @RequestParam("asOf") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime asOf
)
```

This keeps all `/api/v1/account/{account_number}/...` routes co-located on `AccountController` and follows its `@Tag`, `@Operation`, and `@PathVariable("account_number")` conventions.

## 8. Verification Plan

- **Unit tests (`TransactionServiceTest`):** Plain JUnit 5 + Mockito tests covering happy path with mixed debits/credits, no transactions after `asOf`, exact `asOf` boundary, `asOf` before all history, unknown account (`EntityNotFoundException`), and null `asOf` (`IllegalArgumentException`).
- **H2 Persistence & Integration Test (`BalanceAsOfPersistenceTest`):** `@SpringBootTest(webEnvironment = RANDOM_PORT)` with `@ActiveProfiles("local")` running against real Flyway migrations and `hibernate.ddl-auto=validate`. Verifies schema validation, JPA read/write of `TransactionEntity`, exact balance calculation across multiple timestamps, inclusive `asOf` boundary, deterministic `createdAt DESC, id DESC` ordering, cross-account isolation, and HTTP endpoint responses (200 OK and unknown account error).

---

## Feature 1: Account Transaction History

### Schema & Migration

Uses the additive Flyway migration `V1.0.20261228093000__add_transaction_created_at.sql` (detailed in the Monthly Statement Summary section below), which adds `created_at TIMESTAMP(6) NULL DEFAULT NULL` and composite index `idx_banking_core_transaction_account_created_at (account_id, created_at)` to `banking_core_transaction`.

## Entity Changes (`TransactionEntity`)

`model/entity/TransactionEntity.java` includes:

1. `@NoArgsConstructor` and `@AllArgsConstructor` alongside `@Builder` so Hibernate can instantiate `TransactionEntity` on read queries.
2. `@ManyToOne(fetch = FetchType.LAZY)` on `account` (matching `BankAccountEntity.user`).
3. `@Column(name = "created_at") private LocalDateTime createdAt;` with `@PrePersist` defaulting `createdAt` to `LocalDateTime.now(ZoneOffset.UTC)` when unset.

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

## 1. Existing Symbols & Patterns

| Layer | Existing Symbol | Pattern to Match |
|---|---|---|
| Controller | `AccountController` (`@RequestMapping("/api/v1/account")`) | `@RestController`, `@RequiredArgsConstructor`, `@Tag`, `@Operation`, `@GetMapping`, `@PathVariable`, `ResponseEntity.ok(...)` |
| Service | `TransactionService` (`@Service @Transactional`) | Constructor injection via `@RequiredArgsConstructor`, account lookup via `AccountService.readBankAccount(accountNumber)` / `BankAccountRepository.findByNumber(accountNumber)` |
| Repository | `TransactionRepository` (`JpaRepository<TransactionEntity, Long>`) | Spring Data JPA derived queries and `@Query` JPQL |
| Entity | `TransactionEntity` (`@Table(name = "banking_core_transaction")`) | Lombok `@Getter`/`@Setter`/`@Builder` + JPA constructors |
| DTO | `model/dto/response/FundTransferResponse` | Lombok `@Builder`, `@Getter`, `@Setter` (plus `@NoArgsConstructor`, `@AllArgsConstructor` for Jackson deserialization) |
| Exceptions | `SimpleBankingGlobalException`, `EntityNotFoundException`, `GlobalErrorCode`, `GlobalExceptionHandler` | Domain exceptions extend `SimpleBankingGlobalException(code, message)` with a `GlobalErrorCode` constant; `GlobalExceptionHandler` returns `400 Bad Request` with `MediaType.APPLICATION_JSON` `ErrorResponse` |
| Migrations | `src/main/resources/db/migration/V1.0.<timestamp>__<desc>.sql` | Additive Flyway SQL migrations compatible with MySQL 8 and H2 `MODE=MySQL` |

## 2. Shared Schema & Entity Updates

### Flyway Migration

`banking_core_transaction` (created by `V1.0.20210429210839__create_transaction_table.sql`) originally had no timestamp column. Both statement features share the additive migration:

- **File:** `src/main/resources/db/migration/V1.0.20261228093000__add_transaction_created_at.sql`
- **Changes:**
  - `ALTER TABLE banking_core_transaction ADD COLUMN created_at TIMESTAMP(6) NULL DEFAULT NULL;`
  - `CREATE INDEX idx_banking_core_transaction_account_created_at ON banking_core_transaction (account_id, created_at);`
- **Rationale:** `TIMESTAMP(6)` preserves microsecond precision in both MySQL 8 and H2 `MODE=MySQL`, avoids nanosecond round-up on `23:59:59.999999`, and validates cleanly under `spring.jpa.hibernate.ddl-auto=validate` (`application-local.yml`). Leaving `created_at` nullable with `DEFAULT NULL` ensures pre-migration rows without a recorded timestamp are not misattributed to the upgrade timestamp, while new rows are stamped by `@PrePersist` and `TransactionService` write paths.

### `TransactionEntity`

1. Add `@NoArgsConstructor` and `@AllArgsConstructor` — previously `TransactionEntity` had only `@Builder`, which suppresses the JPA-required no-arg constructor and causes Hibernate instantiation failures on reads.
2. Change `account` mapping from `@OneToOne(cascade = CascadeType.ALL)` to `@ManyToOne` (`@JoinColumn(name = "account_id", referencedColumnName = "id")`), matching `BankAccountEntity.user` and the non-unique `account_id` foreign key index on `banking_core_transaction` so an account can hold multiple transactions cleanly.
3. Add `@Column(name = "created_at") private LocalDateTime createdAt;` with a `@PrePersist` hook that defaults `createdAt = LocalDateTime.now(ZoneOffset.UTC)` when null, and populate `.createdAt(LocalDateTime.now(ZoneOffset.UTC))` in `TransactionService` write paths (`utilPayment`, `internalFundTransfer`), keeping all stored timestamps, default statement summary periods (`YearMonth.now(ZoneOffset.UTC)`), and UTC statement exports consistent across server timezones.

---

## 3. Feature A: Monthly Statement Summary

### DTOs (`com.javatodev.finance.model.dto.response`)

- **`TransactionTypeSummary`**: `transactionType`, `transactionCount`, `totalCredits`, `totalDebits`, `netAmount`
- **`StatementSummaryResponse`**: `accountNumber`, `periodStart`, `periodEnd`, `totalTransactionCount`, `totalCredits`, `totalDebits`, `netAmount`, `totalsByType`

### Exception Handling

- `GlobalErrorCode.INVALID_PERIOD = "BANKING-CORE-SERVICE-1002"`
- `InvalidPeriodException extends SimpleBankingGlobalException`

### Repository (`TransactionRepository`)

```java
List<TransactionEntity> findByAccountNumberAndCreatedAtBetweenOrderByCreatedAtDesc(
    String accountNumber, LocalDateTime from, LocalDateTime to
);
```

Spring Data JPA translates `Between` to SQL `created_at BETWEEN ? AND ?`, which is **inclusive** on both `from` and `to`.

### Service (`TransactionService.getStatementSummary`)

1. Resolve and validate `[periodStart, periodEnd]`: reject `month` combined with `from`/`to`, partial `from`/`to`, or `from > to` with `InvalidPeriodException`; for `month` (or default `YearMonth.now()`), use `[YYYY-MM-01T00:00:00, YYYY-MM-<endOfMonth>T23:59:59.999999]`.
2. Verify account exists via `accountService.readBankAccount(accountNumber)`.
3. Fetch matching rows via `findByAccountNumberAndCreatedAtBetweenOrderByCreatedAtDesc`.
4. Group by `TransactionType`, accumulate credits (`amount > 0`), debits (`amount < 0`, absolute value), and `netAmount = totalCredits - totalDebits` at scale 2 (`RoundingMode.HALF_UP`), sorted deterministically by `TransactionType.name()`.

### Controller (`AccountController.getStatementSummary`)

- `GET /api/v1/account/{accountNumber}/statement/summary` with optional `month` (`yyyy-MM`), `from` (ISO `LocalDateTime`), and `to` (ISO `LocalDateTime`).

---

## 4. Feature B: Account Statement Export (JSON & CSV)

### DTOs, Format Resolution & CSV Serializer

- `model/dto/response/StatementExportEntry.java` — projection of a single ledger entry (`transactionId`, `transactionType`, `amount`, `referenceNumber`, `createdAt` as UTC `Instant`).
- `model/dto/response/StatementExportResponse.java` — JSON envelope (`accountNumber`, `from`, `to`, `exportedAt`, `totalTransactions`, `entries`).
- `model/StatementExportFormat.java` — enum `JSON`, `CSV` with `resolve(String formatParam, String acceptHeader)`:
  - Any non-null `formatParam` is treated as explicit (`json` | `csv`, case-insensitive; all others including blank throw `InvalidStatementRequestException`).
  - When `formatParam` is `null`, parses `Accept` via Spring `MediaType.parseMediaTypes`, honoring `q` quality values (including `q=0`), selecting `CSV` only when explicit `text/csv` quality is `> 0` and `>=` `application/json` quality.
- `service/StatementCsvSerializer.java` — stateless utility rendering `StatementExportResponse` into RFC 4180 CSV (`\r\n` CRLF, header row always emitted, fields containing `,`, `"`, `\r`, or `\n` quoted with `""` escaping, and free-text formula-injection neutralization on `transactionId`/`referenceNumber`).

### Exception Handling

- `GlobalErrorCode.INVALID_STATEMENT_REQUEST = "BANKING-CORE-SERVICE-1005"`
- `InvalidStatementRequestException extends SimpleBankingGlobalException`
- `GlobalExceptionHandler.handleGlobalException(...)` explicitly sets `.contentType(MediaType.APPLICATION_JSON)` so error responses remain structured JSON even when the caller sent `Accept: text/csv`.

### Repository (`TransactionRepository`)

```java
@Query("""
    SELECT t FROM TransactionEntity t
    WHERE t.account.number = :accountNumber
      AND (:from IS NULL OR t.createdAt >= :from)
      AND (:to IS NULL OR t.createdAt <= :to)
    ORDER BY t.createdAt DESC, t.id DESC
    """)
List<TransactionEntity> findStatementTransactions(
    @Param("accountNumber") String accountNumber,
    @Param("from") LocalDateTime from,
    @Param("to") LocalDateTime to
);
```

- Uses `>=` and `<=` for inclusive bounds on both ends.
- Orders most-recent-first (`createdAt DESC`) with deterministic tie-breaker `id DESC`.

### Service (`TransactionService.exportStatement` / `exportStatementCsv`)

- `exportStatement(String accountNumber, Instant from, Instant to)`:
  1. Validates `from == null || to == null || !from.isAfter(to)`; otherwise throws `InvalidStatementRequestException`.
  2. Verifies account existence via `bankAccountRepository.findByNumber(accountNumber).orElseThrow(...)`.
  3. Converts optional UTC `Instant` bounds to `LocalDateTime` via `ZoneOffset.UTC` and fetches `transactionRepository.findStatementTransactions(accountNumber, fromUtc, toUtc)`.
  4. Maps each `TransactionEntity` to `StatementExportEntry` (`createdAt` converted to UTC `Instant`, null-safe for pre-migration rows) and wraps in `StatementExportResponse`.
- `exportStatementCsv(String accountNumber, Instant from, Instant to)`:
  - Calls `exportStatement(accountNumber, from, to)` and renders via `StatementCsvSerializer.toCsv(response)`.

### Controller (`AccountController.exportStatement`)

- `GET /api/v1/account/{accountNumber}/statement/export` with optional `from` (ISO `Instant`), `to` (ISO `Instant`), `format`, and `Accept` header.
- For `CSV`: returns `200 OK`, `Content-Type: text/csv; charset=UTF-8`, `Content-Disposition: attachment; filename="statement-{safeAccountNumber}.csv"`.
- For `JSON`: returns `200 OK`, `Content-Type: application/json`, body `StatementExportResponse`.

---

## 5. Verification Plan

1. **Unit tests (`TransactionServiceTest` & `StatementCsvSerializerTest`):** Plain JUnit 5 + Mockito tests covering statement summary aggregation/validation, statement export projection/empty/errors, format negotiation/validation, and RFC 4180 CSV escaping + formula neutralization.
2. **H2 persistence & HTTP integration tests (`StatementSummaryIntegrationTest` & `StatementExportIntegrationTest` with `@ActiveProfiles("local")`):** Run real Flyway migrations + Hibernate `ddl-auto: validate` against H2, verifying both endpoints end-to-end across inclusive boundaries, ordering, empty history, special characters, account isolation, and error responses.
