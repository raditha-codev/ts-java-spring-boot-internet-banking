---
description: Non-negotiable verification and pattern guardrails for core-banking-service changes
trigger: glob
globs: "core-banking-service/**"
---

# Core Banking Verification Guardrails

- Do **not** call a feature done on a compile alone — `./gradlew test` must be green with tests that assert the new behavior.
- Do **not** edit a test to make it pass; fix the code against the acceptance criteria, or flag the test as wrong.
- Do **not** invent new patterns where the repository already establishes one.
- Do **not** include customer-identifying content or identify the requester in PRs or commits.
