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
- **Invalid date range (`from > to`)**: throws `SimpleBankingGlobalException` (`code: "BANKING-CORE-SERVICE-1002"`).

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
- **AC-8 (Invalid date range)**: `from` strictly after `to` raises `SimpleBankingGlobalException` (`BANKING-CORE-SERVICE-1002`).
