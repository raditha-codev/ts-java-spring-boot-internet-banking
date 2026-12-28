# Feature Specification: Balance-as-of-Date Query

## 1. User Need

Core banking consumers, statements, and reconciliation workflows need to query an account's historical balance as of a specific point in time (`asOf`). Because `banking_core_account.actual_balance` reflects the live balance (including seeded opening balances from `V1.0.20210427174721__temp_data.sql` that have no corresponding opening-deposit rows in `banking_core_transaction`), the service must compute the historical balance by starting from the account's current `actualBalance` and reversing all transactions posted strictly after `asOf`.

## 2. Endpoint Contract

- **Method & Path:** `GET /api/v1/account/{account_number}/balance`
- **Controller:** `AccountController` (`@RequestMapping("/api/v1/account")`)
- **Path Parameter:**
  - `account_number` (string, required): The bank account number (`BankAccountEntity.number`).
- **Query Parameter:**
  - `asOf` (ISO-8601 date-time, required, e.g. `2026-01-15T12:00:00`, `2026-01-15T12:00:00Z`, or `2026-01-15T17:30:00+05:30`): Point-in-time cutoff timestamp (inclusive); timestamps with UTC offsets are normalized to UTC before comparison.
- **Success Response (`200 OK`, `AccountBalanceAsOfResponse`):**
  ```json
  {
    "accountNumber": "100015003000",
    "asOf": "2026-01-15T12:00:00",
    "balanceAsOf": 100300.00,
    "currentBalance": 100250.00,
    "reversedTransactionCount": 1
  }
  ```
- **Error Responses:**
  - Unknown `account_number`: `EntityNotFoundException` mapped by `GlobalExceptionHandler` (`400 Bad Request` with `ErrorResponse` code `1000`).
  - Missing or malformed `asOf`: `400 Bad Request`.

## 3. Calculation Semantics

Every row in `banking_core_transaction` stores a signed `amount` delta applied to `banking_core_account.actual_balance` (negative for outgoing fund transfers and utility payments; positive for incoming fund transfers).

For a given account and cutoff `asOf`:

```text
balanceAsOf = currentActualBalance - SUM(tx.amount for tx where tx.account = account AND tx.createdAt > asOf)
```

- **Boundary Semantics (Inclusive `asOf`):** Transactions with `createdAt <= asOf` (including `createdAt == asOf`) are **included** in `balanceAsOf` and are **not** reversed. Only transactions with `createdAt > asOf` are reversed.
- **Ordering:** Reversed transactions are retrieved most-recent-first (`createdAt DESC, id DESC`) for deterministic auditing and consistency with transaction history queries.
- **Account Isolation:** Only transactions linked to the requested `account_number` affect its calculation.

## 4. Acceptance Criteria & Edge Cases

| # | Scenario | Expected Behavior |
|---|----------|-------------------|
| AC-1 | Mixed credits and debits after `asOf` | `balanceAsOf` equals `currentBalance - sum(amounts after asOf)` with exact `BigDecimal` precision; `reversedTransactionCount` matches the count of reversed rows. |
| AC-2 | No transactions after `asOf` (e.g. `asOf` in the future or account has no transactions) | `balanceAsOf` equals `currentBalance`; `reversedTransactionCount` is `0`. |
| AC-3 | Exact `asOf` timestamp boundary (`tx.createdAt == asOf`) | The transaction at `asOf` is **included** in `balanceAsOf` (not reversed); only transactions strictly after `asOf` are reversed. |
| AC-4 | `asOf` before all transaction history | All transactions for the account are reversed, recovering the account's seeded/opening balance prior to its first transaction. |
| AC-5 | Unknown account number | Throws `EntityNotFoundException` without querying transactions. |
| AC-6 | Multiple accounts with overlapping transaction timestamps | Transactions belonging to other accounts are excluded from the query and calculation. |
| AC-7 | Null `asOf` in direct service call | Throws `IllegalArgumentException`. |

---

# Feature Specification: Account Statement & Transaction History

## User Need

Account holders and downstream banking services need a read endpoint to retrieve a paginated, filterable transaction history (statement) for a specific bank account. Currently, `core-banking-service` records ledger rows in `banking_core_transaction` during fund transfers (`POST /api/v1/transaction/fund-transfer`) and utility payments (`POST /api/v1/transaction/util-payment`), but exposes no way to query them.

## Endpoint Contract

`GET /api/v1/account/{accountNumber}/transactions`

### Path Parameters

| Name | Type | Required | Description |
|---|---|---|---|
| `accountNumber` | `String` | Yes | Bank account number (`BankAccountEntity.number`). |

### Query Parameters

| Name | Type | Required | Default | Description |
|---|---|---|---|---|
| `from` | ISO-8601 `LocalDateTime` (e.g. `2026-01-01T00:00:00`) | No | Unbounded | Inclusive lower bound on `createdAt` (`createdAt >= from`). |
| `to` | ISO-8601 `LocalDateTime` (e.g. `2026-01-31T23:59:59`) | No | Unbounded | Inclusive upper bound on `createdAt` (`createdAt <= to`). |
| `type` | `TransactionType` (`FUND_TRANSFER`, `UTILITY_PAYMENT`) | No | All types | Optional filter by transaction type. |
| `page` | `int` (0-indexed) | No | `0` | Page number (bound via Spring `Pageable`). |
| `size` | `int` | No | `20` | Page size (bound via Spring `Pageable`). |

### Response (`200 OK`)

```json
{
  "accountNumber": "100015003000",
  "transactions": [
    {
      "id": 2,
      "transactionId": "c2f0c57e-1234-4b2a-9a10-000000000002",
      "transactionType": "UTILITY_PAYMENT",
      "amount": -50.00,
      "referenceNumber": "REF-100",
      "createdAt": "2026-01-15T12:00:00"
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

### Error Responses

Handled by `GlobalExceptionHandler`:
- **Unknown account**: throws `EntityNotFoundException` (`code: "BANKING-CORE-SERVICE-1000"`).
- **Invalid date range (`from > to`)**: throws `SimpleBankingGlobalException` (`code: "BANKING-CORE-SERVICE-1003"`).

## Ordering, Filtering, and Pagination

1. **Ordering**: Always ordered **most-recent-first** (`createdAt DESC`, tie-broken deterministically by `id DESC`).
2. **Date-range filtering**: Both `from` and `to` are **inclusive** (`createdAt >= from` and `createdAt <= to`). Either or both bounds may be omitted.
3. **Transaction-type filtering**: When `type` is provided, only transactions matching `TransactionType` are returned; when omitted, all types are returned.
4. **Pagination**: Standard 0-indexed `page` and `size` parameters return the requested slice along with `page`, `size`, `totalElements`, and `totalPages`.

## Acceptance Criteria & Edge Cases

- **AC-1 (Happy path & ordering)**: Returns transactions belonging only to `{accountNumber}`, ordered most-recent-first (`createdAt DESC, id DESC`). Transactions on other accounts are excluded.
- **AC-2 (Inclusive date boundaries)**: A transaction whose `createdAt` equals `from` or equals `to` is **included** in the result. Transactions strictly before `from` or strictly after `to` are excluded.
- **AC-3 (Open-ended date bounds)**: Supplying only `from` returns all transactions with `createdAt >= from`; supplying only `to` returns all transactions with `createdAt <= to`.
- **AC-4 (Type filter)**: Supplying `type=FUND_TRANSFER` or `type=UTILITY_PAYMENT` returns only matching rows, composable with `from`/`to` and pagination.
- **AC-5 (Pagination)**: Requesting `page` and `size` returns the exact slice with accurate `page`, `size`, `totalElements`, and `totalPages`.
- **AC-6 (Empty result)**: An existing account with zero transactions (or zero matching filters) returns `200 OK` with `transactions: []`, `totalElements: 0`, `totalPages: 0`.
- **AC-7 (Unknown account)**: A non-existent `accountNumber` raises `EntityNotFoundException` (`BANKING-CORE-SERVICE-1000`).
- **AC-8 (Invalid date range)**: `from` strictly after `to` raises `SimpleBankingGlobalException` (`BANKING-CORE-SERVICE-1003`).

---

# Feature Specification: Monthly Statement Summary

## Overview

Account holders and downstream banking clients need a consolidated statement summary for a bank account over a calendar month or explicit date-time period. Rather than fetching and summing individual ledger rows client-side, `core-banking-service` exposes a read endpoint that returns transaction counts, total credits, total debits, and net movement grouped by `TransactionType`, alongside overall period totals.

## Endpoint Contract

```
GET /api/v1/account/{accountNumber}/statement/summary
```

### Path Parameters

| Parameter | Type | Required | Description |
|---|---|---|---|
| `accountNumber` | `String` | Yes | Bank account number (`BankAccountEntity.number`, e.g. `100015003000`). |

### Query Parameters

| Parameter | Type | Required | Format | Description |
|---|---|---|---|---|
| `month` | `YearMonth` | No | `yyyy-MM` (ISO-8601) | Calendar month to summarize (e.g. `2026-03`). Resolves to inclusive `[YYYY-MM-01T00:00:00, YYYY-MM-<endOfMonth>T23:59:59.999999]`. |
| `from` | `LocalDateTime` | No | ISO-8601 (`yyyy-MM-dd'T'HH:mm:ss[.SSSSSS]`) | Inclusive period start timestamp. Must be paired with `to`. |
| `to` | `LocalDateTime` | No | ISO-8601 (`yyyy-MM-dd'T'HH:mm:ss[.SSSSSS]`) | Inclusive period end timestamp. Must be paired with `from`. |

Period resolution rules:
- If `month` is supplied (and neither `from` nor `to` is supplied), summarize that calendar month.
- If both `from` and `to` are supplied (and `month` is omitted), summarize the inclusive range `[from, to]`.
- If none of `month`, `from`, or `to` is supplied, default to the current calendar month (`YearMonth.now()`).
- Combining `month` with `from` or `to`, supplying only one of `from`/`to`, or supplying `from > to` is rejected with `400 Bad Request` (`ErrorResponse` code `BANKING-CORE-SERVICE-1002`).

### Response (`200 OK`)

```json
{
  "accountNumber": "100015003000",
  "periodStart": "2026-03-01T00:00:00",
  "periodEnd": "2026-03-31T23:59:59.999999",
  "totalTransactionCount": 3,
  "totalCredits": 500.00,
  "totalDebits": 175.50,
  "netAmount": 324.50,
  "totalsByType": [
    {
      "transactionType": "FUND_TRANSFER",
      "transactionCount": 2,
      "totalCredits": 500.00,
      "totalDebits": 125.00,
      "netAmount": 375.00
    },
    {
      "transactionType": "UTILITY_PAYMENT",
      "transactionCount": 1,
      "totalCredits": 0.00,
      "totalDebits": 50.50,
      "netAmount": -50.50
    }
  ]
}
```

### Debit / Credit Sign Convention

Matches existing `TransactionService` ledger writes (`banking_core_transaction.amount`):
- **Credit (`amount > 0`)**: incoming inflows (e.g. receiver leg of `FUND_TRANSFER`). Adds `amount` to `totalCredits`.
- **Debit (`amount < 0`)**: outgoing outflows (e.g. sender leg of `FUND_TRANSFER`, `UTILITY_PAYMENT`). Adds `amount.abs()` to `totalDebits` (non-negative magnitude).
- **Net (`netAmount`)**: signed movement `totalCredits - totalDebits` (negative when debits exceed credits).
- All monetary totals are normalized to 2 decimal places (`scale = 2`).

### Ordering

- `totalsByType` contains only `TransactionType` values that have at least one transaction in the period.
- Entries in `totalsByType` are ordered deterministically by `TransactionType.name()` ascending (`FUND_TRANSFER`, then `UTILITY_PAYMENT`).

## Acceptance Criteria & Edge Cases

1. **Happy path aggregation**: Mixed `FUND_TRANSFER` (credits and debits) and `UTILITY_PAYMENT` (debits) transactions for an account in the period produce accurate per-type counts, `totalCredits`, `totalDebits`, `netAmount`, and matching overall totals.
2. **Debit/credit sign handling**: Positive amounts accumulate into `totalCredits` only; negative amounts accumulate their absolute value into `totalDebits` only; `netAmount` equals `totalCredits - totalDebits` (including negative net when debits exceed credits).
3. **Inclusive period boundaries**: Transactions with `createdAt == periodStart` and `createdAt == periodEnd` are **included**; transactions strictly before `periodStart` or strictly after `periodEnd` are **excluded**.
4. **Empty period**: An existing account with zero transactions in the requested period returns `200 OK` with `totalTransactionCount = 0`, `totalCredits = 0.00`, `totalDebits = 0.00`, `netAmount = 0.00`, and `totalsByType = []`.
5. **Account isolation**: Transactions belonging to other accounts in the same period do not affect the requested account's summary.
6. **Unknown account**: Requesting a summary for a non-existent `accountNumber` throws `EntityNotFoundException` (`BANKING-CORE-SERVICE-1000`), handled by `GlobalExceptionHandler`.
7. **Invalid period parameters**: `from > to`, partial `from`/`to`, or combining `month` with `from`/`to` throws `InvalidPeriodException` (`BANKING-CORE-SERVICE-1002`), returning `400 Bad Request` with `ErrorResponse`.
8. **Deterministic grouping order**: `totalsByType` is always ordered by `TransactionType.name()` ascending regardless of repository/database row order.
