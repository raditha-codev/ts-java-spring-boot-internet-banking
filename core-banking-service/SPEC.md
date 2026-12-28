# Specification: Account Statement Export (JSON & CSV)

## 1. User Need

Account holders and downstream reporting consumers need to export a bank account's transaction history from `core-banking-service` as either structured JSON or RFC 4180 CSV, optionally scoped to an inclusive UTC date/time window.

## 2. Endpoint Contract

- **Method & Path:** `GET /api/v1/account/{accountNumber}/statement/export`
- **Controller:** `com.javatodev.finance.controller.AccountController`
- **Path Variable:**
  - `accountNumber` (required, `String`): Bank account number (`BankAccountEntity.number`).
- **Query Parameters:**
  - `from` (optional, ISO-8601 UTC `Instant`, e.g. `2026-01-01T00:00:00Z`): Inclusive lower bound on `createdAt`. When omitted, no lower bound is applied.
  - `to` (optional, ISO-8601 UTC `Instant`, e.g. `2026-01-31T23:59:59Z`): Inclusive upper bound on `createdAt`. When omitted, no upper bound is applied.
  - `format` (optional, `json` | `csv`, case-insensitive): Explicit projection format. When omitted, negotiated from the HTTP `Accept` header (`text/csv` selects CSV; all other values or absence default to JSON).

### 2.1 JSON Projection (`format=json` or default)

- **HTTP Status:** `200 OK`
- **Content-Type:** `application/json`
- **Body (`StatementExportResponse`):**
  ```json
  {
    "accountNumber": "100015003000",
    "from": "2026-01-01T00:00:00Z",
    "to": "2026-01-31T23:59:59Z",
    "exportedAt": "2026-12-28T09:30:00Z",
    "totalTransactions": 2,
    "entries": [
      {
        "transactionId": "tx-002",
        "transactionType": "UTILITY_PAYMENT",
        "amount": -50.00,
        "referenceNumber": "REF-200",
        "createdAt": "2026-01-15T12:00:00Z"
      }
    ]
  }
  ```

### 2.2 CSV Projection (`format=csv` or `Accept: text/csv`)

- **HTTP Status:** `200 OK`
- **Content-Type:** `text/csv; charset=UTF-8`
- **Content-Disposition:** `attachment; filename="statement-{sanitizedAccountNumber}.csv"`
- **Columns (Header Row — always emitted):**
  `transactionId,transactionType,amount,referenceNumber,createdAt`
- **Formatting & Escaping (RFC 4180):**
  - Line terminator: CRLF (`\r\n`).
  - Null values serialize as empty string.
  - Any field containing a comma (`,`), double quote (`"`), carriage return (`\r`), or line feed (`\n`) is enclosed in double quotes (`"`), with embedded double quotes doubled (`""`).
  - Free-text fields (`transactionId`, `referenceNumber`) starting with `=`, `+`, `-`, `@`, `\t`, or `\r` are prefixed with `'` to neutralize spreadsheet formula injection; numeric `amount` values are unaffected.
  - `amount` uses `BigDecimal.toPlainString()` (no scientific notation, sign preserved).
  - `createdAt` uses ISO-8601 UTC (`Instant.toString()`).

## 3. Filtering & Ordering

- **Ordering:** Most-recent-first (`createdAt DESC`), with deterministic tie-breaker `id DESC` when multiple transactions share the same `createdAt` instant.
- **Date-Range Bounds:** **Inclusive** on both ends (`createdAt >= from` and `createdAt <= to`).
  - Both `from` and `to` omitted: all transactions for the account.
  - Only `from` provided: all transactions with `createdAt >= from`.
  - Only `to` provided: all transactions with `createdAt <= to`.
  - Both `from` and `to` provided: all transactions with `from <= createdAt <= to`.

## 4. Acceptance Criteria & Edge Cases

1. **Happy path (JSON & CSV):** Returns all matching transactions for an existing account in most-recent-first order (`createdAt DESC, id DESC`), projecting `transactionId`, `transactionType`, `amount`, `referenceNumber`, and `createdAt`.
2. **Exact range boundaries (inclusive):** Transactions whose `createdAt` equals `from` or equals `to` (including `from == to`) are included; transactions strictly before `from` or strictly after `to` are excluded.
3. **Empty history:** An existing account with zero matching transactions returns `200 OK`:
   - JSON: `totalTransactions: 0`, `entries: []`.
   - CSV: header row only (`transactionId,transactionType,amount,referenceNumber,createdAt\r\n`).
4. **Unknown account:** Requesting an export for a non-existent `accountNumber` throws `EntityNotFoundException` (`GlobalErrorCode.ERROR_ENTITY_NOT_FOUND`), returning `400 Bad Request` with `ErrorResponse` via `GlobalExceptionHandler` (matching `AccountService.readBankAccount`).
5. **Invalid date range (`from > to`):** Throws `InvalidStatementRequestException` (`SimpleBankingGlobalException`), returning `400 Bad Request` with `ErrorResponse`.
6. **Unsupported `format` parameter:** Values other than `json` or `csv` (case-insensitive) throw `InvalidStatementRequestException`, returning `400 Bad Request` with `ErrorResponse`.
7. **Special characters in CSV fields:** Values containing commas, double quotes, CR, or LF (e.g., `referenceNumber = "INV, \"Q4\"\nLine2"`) are properly RFC 4180 quoted and escaped without corrupting column alignment.
8. **Persistence compatibility:** Flyway migrations apply cleanly on H2 (`local` profile, `ddl-auto: validate`) and MySQL, and JPA reads of `TransactionEntity` support multiple transactions per account.
