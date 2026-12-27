# Account Statement & Transaction History — Technical Design

All changes are confined to `core-banking-service` and follow existing repository conventions (Lombok `@RequiredArgsConstructor`, `@Builder`, Spring Data JPA, Flyway versioned migrations, and springdoc `@Tag`/`@Operation`).

## 1. Schema Migration (Flyway)

- **File**: `src/main/resources/db/migration/V1.0.20261227091500__add_created_at_to_transaction.sql`
- **Rule**: Additive migration only; existing applied migrations (`V1.0.20210427174638__...`, `V1.0.20210427174721__...`, `V1.0.20210429210839__...`) are untouched.
- **DDL**:
  ```sql
  ALTER TABLE `banking_core_transaction`
      ADD COLUMN `created_at` timestamp(6) DEFAULT CURRENT_TIMESTAMP(6);
  ```
- Compatible with both MySQL (production) and H2 in `MODE=MySQL` (local profile and persistence tests).

## 2. Entity (`TransactionEntity`)

- **File**: `src/main/java/com/javatodev/finance/model/entity/TransactionEntity.java`
- **JPA read support**: Add `@NoArgsConstructor` and `@AllArgsConstructor` alongside `@Builder` so Hibernate can instantiate `TransactionEntity` when reading rows.
- **Timestamp mapping**: Add:
  ```java
  @Column(name = "created_at", updatable = false)
  private LocalDateTime createdAt;

  @PrePersist
  protected void onCreate() {
      if (this.createdAt == null) {
          this.createdAt = LocalDateTime.now();
      }
  }
  ```
  Existing write paths (`TransactionService.fundTransfer`, `utilPayment`) continue to work unchanged and automatically receive a timestamp; tests can also set explicit timestamps via the builder.
- **Association fix**: Change `account` from `@OneToOne(cascade = CascadeType.ALL)` to `@ManyToOne` with `@JoinColumn(name = "account_id", referencedColumnName = "id")`, matching `BankAccountEntity.user` and the non-unique `account_id` foreign key in `banking_core_transaction` so multiple transactions can be persisted and read for the same account.

## 3. DTO (`TransactionHistoryDto`)

- **File**: `src/main/java/com/javatodev/finance/model/dto/TransactionHistoryDto.java`
- **Style**: Lombok `@Data`, `@Builder`, `@NoArgsConstructor`, `@AllArgsConstructor` (consistent with `model/dto/` classes).
- **Fields**: `id` (`Long`), `amount` (`BigDecimal`), `type` (`TransactionType`), `referenceNumber` (`String`), `timestamp` (`LocalDateTime`).

## 4. Repository (`TransactionRepository`)

- **File**: `src/main/java/com/javatodev/finance/repository/TransactionRepository.java`
- **Query**:
  ```java
  List<TransactionEntity> findByAccountNumberOrderByCreatedAtDescIdDesc(String accountNumber);
  ```
  Returns all transactions for `account.number` ordered most-recent-first (`created_at DESC, id DESC`).

## 5. Service (`TransactionService`)

- **File**: `src/main/java/com/javatodev/finance/service/TransactionService.java`
- **Method**:
  ```java
  public Page<TransactionHistoryDto> getTransactionHistory(
      String accountNumber,
      LocalDateTime from,
      LocalDateTime to,
      TransactionType type,
      Pageable pageable
  )
  ```
- **Flow**:
  1. Validate account existence via `accountService.readBankAccount(accountNumber)` (throws `EntityNotFoundException` for unknown accounts, matching `fundTransfer` and `utilPayment`).
  2. Query `transactionRepository.findByAccountNumberOrderByCreatedAtDescIdDesc(accountNumber)`.
  3. Apply optional filters preserving repository order:
     - `type`: keep when `type == null || tx.getTransactionType() == type`.
     - `from`: keep when `from == null || (tx.getCreatedAt() != null && !tx.getCreatedAt().isBefore(from))` (inclusive).
     - `to`: keep when `to == null || (tx.getCreatedAt() != null && !tx.getCreatedAt().isAfter(to))` (inclusive).
  4. Map each matching `TransactionEntity` to `TransactionHistoryDto`.
  5. Slice according to `pageable` and return `new PageImpl<>(pageContent, effectivePageable, filtered.size())` (returning an empty content list when the requested offset is at or beyond `filtered.size()`).

## 6. Controller (`AccountController`)

- **File**: `src/main/java/com/javatodev/finance/controller/AccountController.java`
- **Dependency**: Inject `private final TransactionService transactionService;` via existing `@RequiredArgsConstructor`.
- **Endpoint**:
  ```java
  @Operation(
      summary = "Get Account Transaction History",
      description = "Retrieve paginated transaction history for a bank account ordered most-recent-first with optional inclusive date-range and type filters"
  )
  @GetMapping("/{accountNumber}/transactions")
  public ResponseEntity<Page<TransactionHistoryDto>> getAccountTransactions(
      @PathVariable("accountNumber") String accountNumber,
      @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
      @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
      @RequestParam(value = "type", required = false) TransactionType type,
      @PageableDefault(size = 20) Pageable pageable
  )
  ```
- Placed on `AccountController` because it already owns `@RequestMapping("/api/v1/account")` and `@Tag(name = "Account Controller", ...)`.

## 7. Verification Strategy

- **Unit tests (`TransactionServiceTest`)**: Plain JUnit 5 + Mockito tests covering happy path & DTO mapping, empty result, most-recent-first ordering, inclusive `from`/`to` date-range boundaries (exact matches included, outside bounds excluded), `type` filtering, pagination (multiple pages + out-of-range page), and unknown account (`EntityNotFoundException`).
- **H2 persistence test (`TransactionRepositoryTest`)**: Spring Boot test under the `local` profile running real Flyway migrations (including the new `created_at` migration) with Hibernate `ddl-auto: validate`, persisting multiple `TransactionEntity` rows for an account and asserting `findByAccountNumberOrderByCreatedAtDescIdDesc` and end-to-end `GET /api/v1/account/{accountNumber}/transactions` behavior.
- **Gate**: `./gradlew test` green in `core-banking-service`.
