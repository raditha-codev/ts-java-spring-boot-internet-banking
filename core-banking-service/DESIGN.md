# Technical Design: Account Statement & Transaction History

## Schema & Migration

Existing table `banking_core_transaction` (`V1.0.20210429210839__create_transaction_table.sql`) has no timestamp column. Following the repo's additive Flyway convention (`V1.0.<timestamp>__<description>.sql`), we add:

- `src/main/resources/db/migration/V1.0.20261228100000__add_created_at_to_transaction_table.sql`
  - Adds `created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)` to `banking_core_transaction` (microsecond precision so fractional-second timestamps and boundaries are preserved in MySQL and H2).
  - Adds composite index `idx_transaction_account_created_at (account_id, created_at)` to support per-account date-range and most-recent-first queries.
  - Existing applied migrations are left untouched.

## Entity Changes (`TransactionEntity`)

`model/entity/TransactionEntity.java` currently has two latent JPA read bugs and lacks a timestamp field:

1. **Missing no-arg constructor**: `@Builder` without `@NoArgsConstructor` / `@AllArgsConstructor` prevents Hibernate from instantiating `TransactionEntity` on read queries. Add `@NoArgsConstructor` and `@AllArgsConstructor`.
2. **Incorrect relationship cardinality**: `account` is mapped with `@OneToOne(cascade = CascadeType.ALL)`, which misrepresents the many-transactions-to-one-account ledger relationship and risks cascading deletes to `BankAccountEntity`. Change to `@ManyToOne(fetch = FetchType.LAZY)` (matching `BankAccountEntity.user`).
3. **Timestamp column**: Add `@Column(name = "created_at", nullable = false) private LocalDateTime createdAt;` with a `@PrePersist` hook that defaults `createdAt` to `LocalDateTime.now()` when unset so existing `fundTransfer` and `utilPayment` writes populate `created_at` automatically while tests can pass explicit timestamps.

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
