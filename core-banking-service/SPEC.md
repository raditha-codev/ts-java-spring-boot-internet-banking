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
