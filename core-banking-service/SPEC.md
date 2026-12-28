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
