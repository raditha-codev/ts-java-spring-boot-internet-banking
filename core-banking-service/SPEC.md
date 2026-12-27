# Account Statement & Transaction History — Specification

## User Need

Account holders and downstream banking services need to retrieve an account's transaction history (statement) in reverse chronological order, narrowed by date range and transaction type, and paged for large histories.

## Endpoint Contract

`GET /api/v1/account/{accountNumber}/transactions`

### Path Parameters

| Parameter | Type | Required | Description |
| --- | --- | --- | --- |
| `accountNumber` | `String` | Yes | Bank account number (`BankAccountEntity.number`). |

### Query Parameters

| Parameter | Type | Required | Default | Description |
| --- | --- | --- | --- | --- |
| `from` | ISO-8601 `LocalDateTime` (e.g. `2026-01-01T00:00:00`) | No | Unbounded | Inclusive lower bound on transaction timestamp. |
| `to` | ISO-8601 `LocalDateTime` (e.g. `2026-01-31T23:59:59`) | No | Unbounded | Inclusive upper bound on transaction timestamp. |
| `type` | `TransactionType` (`FUND_TRANSFER`, `UTILITY_PAYMENT`) | No | All types | Filter transactions by type. |
| `page` | `int` (0-based) | No | `0` | Page index (Spring `Pageable`). |
| `size` | `int` | No | `20` | Page size (Spring `Pageable`). |

### Response (`200 OK`)

A Spring `Page<TransactionHistoryDto>` JSON payload whose `content` array contains items with:

```json
{
  "id": 101,
  "amount": -25.00,
  "type": "FUND_TRANSFER",
  "referenceNumber": "100015003001",
  "timestamp": "2026-01-15T10:30:00"
}
```

### Error Responses

- **Unknown account**: throws `EntityNotFoundException` (`GlobalErrorCode.ERROR_ENTITY_NOT_FOUND` = `"1000"`), handled by `GlobalExceptionHandler` (`400 Bad Request` with `ErrorResponse`, matching existing `AccountController` and `TransactionController` behavior).

## Acceptance Criteria

1. **Happy path & ordering**: For an existing account with transactions, the endpoint returns transactions ordered **most-recent-first** (`timestamp DESC`, tie-broken by `id DESC`).
2. **DTO mapping**: Each returned `TransactionHistoryDto` maps `id`, `amount`, `type` (from `transactionType`), `referenceNumber`, and `timestamp` (from `createdAt`).
3. **Inclusive date-range filtering**:
   - When `from` is supplied, transactions with `timestamp >= from` are included; transactions strictly before `from` are excluded.
   - When `to` is supplied, transactions with `timestamp <= to` are included; transactions strictly after `to` are excluded.
   - Transactions whose `timestamp` equals `from` or equals `to` **must be included** (inclusive on both ends).
   - Either bound may be omitted independently.
4. **Transaction-type filtering**: When `type` is supplied, only transactions matching that `TransactionType` are returned. When omitted, all types are returned.
5. **Pagination**: Results respect `page` and `size` parameters and return accurate `totalElements`, `totalPages`, `number`, and `size` metadata for the filtered result set.

## Edge Cases

- **Empty result**: An existing account with no transactions (or none matching the active filters) returns `200 OK` with an empty `content` list and `totalElements: 0`.
- **Range boundaries**: Transactions stamped at the exact `from` instant or exact `to` instant are included; transactions 1 nanosecond/second outside either bound are excluded.
- **Inverted range (`from > to`)**: Returns an empty page (`content: []`, `totalElements: 0`).
- **Out-of-range page**: Requesting a `page` beyond the last available page returns an empty `content` list while preserving `totalElements`.
- **Unknown account**: Requesting transactions for an `accountNumber` that does not exist in `banking_core_account` throws `EntityNotFoundException`.
