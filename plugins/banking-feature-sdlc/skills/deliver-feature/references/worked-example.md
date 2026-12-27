# Worked Example — Real Divergence Caught by the Verification Loop

Delivering an "Account Statement & Transaction History" endpoint
(`GET /api/v1/account/{accountNumber}/transactions`) with date-range filtering,
the first implementation filtered the range with strictly exclusive bounds
(`timestamp.isAfter(from) && timestamp.isBefore(to)`). It compiled and the happy
path passed. The boundary test failed:

```text
TransactionServiceTest > getTransactionHistory_includesBoundaryTransactions FAILED
  org.opentest4j.AssertionFailedError:
  Expected size: 3 but was: 1
  A transaction whose timestamp equals the range end was dropped.
```

The acceptance criteria said the range is **inclusive** on both ends. The fix was
to use inclusive comparison (Spring Data `Between` is inclusive, or `!isAfter` /
`!isBefore`), not to relax the test. Re-running the suite went green:

```text
BUILD SUCCESSFUL
  TransactionServiceTest — all tests PASSED
```

A "compiles and looks reasonable" review would have shipped a statement that
silently omits the last transaction of a period — exactly the kind of defect a
banking reconciliation would surface in production. The boundary test caught it
before the PR was opened.
