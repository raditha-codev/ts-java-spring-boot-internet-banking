# Technical Design: Balance-as-of-Date Query

## 1. Overview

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
