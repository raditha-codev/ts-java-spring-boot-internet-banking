# Technical Design: Account Statement Export

## 1. Schema & Flyway Migration

Existing transaction table (`V1.0.20210429210839__create_transaction_table.sql`) has no timestamp column. Applied migrations are immutable, so we add an additive migration:

- **File:** `src/main/resources/db/migration/V1.0.20261228093000__add_transaction_created_at.sql`
- **Changes:**
  - `ALTER TABLE banking_core_transaction ADD COLUMN created_at timestamp(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6);`
  - `CREATE INDEX idx_transaction_account_created_at ON banking_core_transaction (account_id, created_at);`
- **Dialect note:** `timestamp(6)` with `DEFAULT CURRENT_TIMESTAMP(6)` is valid in both MySQL 8 and H2 (`MODE=MySQL` in `application-local.yml`), and validates under `spring.jpa.hibernate.ddl-auto: validate` against `java.time.Instant`.

## 2. Entity Updates (`TransactionEntity`)

`com.javatodev.finance.model.entity.TransactionEntity` previously only supported writes and had two JPA read defects:

1. **Missing no-args constructor:** `@Builder` without `@NoArgsConstructor` / `@AllArgsConstructor` prevents Hibernate from instantiating `TransactionEntity` on `SELECT` queries. Add `@NoArgsConstructor` and `@AllArgsConstructor`.
2. **Relationship cardinality:** `account` was annotated `@OneToOne(cascade = CascadeType.ALL)`. An account owns many transactions; change to `@ManyToOne` with `@JoinColumn(name = "account_id", referencedColumnName = "id")` (matching `BankAccountEntity.user`).
3. **Timestamp field:** Add `@Column(name = "created_at", nullable = false) private Instant createdAt;` with a `@PrePersist` fallback setting `Instant.now()` when null, and populate `.createdAt(Instant.now())` in `TransactionService` write paths (`utilPayment`, `internalFundTransfer`).

## 3. DTOs & CSV Serializer

Following the Lombok `@Builder` / `@Getter` / `@Setter` conventions in `model/dto/response`:

- `model/dto/response/StatementExportEntry.java` — projection of a single ledger entry (`transactionId`, `transactionType`, `amount`, `referenceNumber`, `createdAt`).
- `model/dto/response/StatementExportResponse.java` — JSON envelope (`accountNumber`, `from`, `to`, `exportedAt`, `totalTransactions`, `entries`).
- `model/StatementExportFormat.java` — enum `JSON`, `CSV` with `resolve(String formatParam, String acceptHeader)` parsing `format` (case-insensitive) or falling back to `Accept` header (`text/csv` → `CSV`, else `JSON`), throwing `InvalidStatementRequestException` on unrecognized `format` values.
- `service/StatementCsvSerializer.java` — stateless component/utility (`@Component` or pure helper) converting `StatementExportResponse` (or `List<StatementExportEntry>`) into RFC 4180 CSV (`\r\n` line endings, header row always emitted, fields containing `,`, `"`, `\r`, or `\n` quoted with `""` escaping).

## 4. Repository Query (`TransactionRepository`)

Extend `com.javatodev.finance.repository.TransactionRepository` with a single inclusive JPQL query:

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
    @Param("from") Instant from,
    @Param("to") Instant to
);
```

- Uses `>=` and `<=` for inclusive bounds on both ends.
- Orders most-recent-first (`createdAt DESC`) with deterministic tie-breaker `id DESC`.

## 5. Service Layer (`TransactionService`)

Add read methods to `com.javatodev.finance.service.TransactionService` (keeping the existing 3-arg constructor signature untouched so existing tests like `TransactionServiceTest` remain compatible — `StatementCsvSerializer` is stateless and can be instantiated or invoked directly):

- `exportStatement(String accountNumber, Instant from, Instant to)`:
  1. Validates `from == null || to == null || !from.isAfter(to)`; otherwise throws `InvalidStatementRequestException`.
  2. Verifies account existence via `bankAccountRepository.findByNumber(accountNumber).orElseThrow(EntityNotFoundException::new)`.
  3. Fetches `transactionRepository.findStatementTransactions(accountNumber, from, to)`.
  4. Maps each `TransactionEntity` to `StatementExportEntry` and wraps in `StatementExportResponse`.
- `exportStatementCsv(String accountNumber, Instant from, Instant to)`:
  - Calls `exportStatement(accountNumber, from, to)` and renders via `StatementCsvSerializer.toCsv(response)`.

## 6. Controller Endpoint (`AccountController`)

Extend `com.javatodev.finance.controller.AccountController` (`@RequestMapping("/api/v1/account")`, `@Tag(name = "Account Controller", ...)`):

- Inject `TransactionService` via `@RequiredArgsConstructor` (existing `AccountService` + new `TransactionService`).
- Add `@Operation` + `@GetMapping("/{accountNumber}/statement/export")`:
  - Resolves `StatementExportFormat` from `format` query param and `Accept` header.
  - For `CSV`: returns `200 OK`, `Content-Type: text/csv; charset=UTF-8`, `Content-Disposition: attachment; filename="statement-{safeAccountNumber}.csv"`, body from `StatementCsvSerializer.toCsv(statement)`.
  - For `JSON`: returns `200 OK`, `Content-Type: application/json`, body `StatementExportResponse`.

## 7. Exception Handling

- `exception/InvalidStatementRequestException.java` extends `SimpleBankingGlobalException` with `GlobalErrorCode.INVALID_STATEMENT_REQUEST = "BANKING-CORE-SERVICE-1002"`.
- Handled automatically by `GlobalExceptionHandler.handleGlobalException(...)` returning `400 Bad Request` with structured `ErrorResponse`.

## 8. Verification Plan

1. **Unit tests (`TransactionServiceTest` & `StatementCsvSerializerTest`):** Plain JUnit 5 + Mockito tests covering happy path, empty export, unknown account, invalid date range (`from > to`), format negotiation/validation, and RFC 4180 CSV escaping (commas, quotes, newlines, nulls, negative amounts).
2. **H2 persistence & HTTP integration test (`StatementExportIntegrationTest` with `@ActiveProfiles("local")`):** Runs real Flyway migrations + Hibernate `ddl-auto: validate`, persists multiple transactions for a seeded account with controlled timestamps (including exact boundary timestamps and special characters), and verifies both JSON and CSV HTTP responses, headers, ordering (`createdAt DESC, id DESC`), inclusive boundaries, empty history, and unknown account error handling.
