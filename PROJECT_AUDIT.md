# PayFlow Implementation Audit

Audit date: 2026-12-18

## 1. Service Boundaries & Classification

| Service | Port | Schema | Status | Notes |
|---|---:|---|---|---|
| **User Service** | 8083 | `payflow_users` | Implemented & Verified | Registration, BCrypt login/JWT (`userId`, `role`), profile read/update, phone lookup, admin role management, Flyway V1/V2 legacy import. Fixed `/api/internal/**` permit rule in `UserSecurityConfig` and constant-time internal token validation. |
| **Wallet Service** | 8084 | `payflow_wallets` | Implemented & Verified | Double-entry journals (`ledger_journals`, `ledger_entries`), `AVAILABLE`/`HOLD`/`DEMO_SOURCE` accounts, idempotent `reserve`, `settle`, `release`, `change`, `ledger`, row-locked concurrency control, reconciliation check. Added `holdBalance` reporting and user ledger endpoint. |
| **Payment Service** | 8086 | `payflow_payments` | Implemented & Verified | Database-backed idempotency on `(sender_id, idempotency_key)` + SHA-256 request hash, state machine, `MockPaymentGateway`, `PayRescueSweeper`, recovery decisions, transactional `payment_outbox`, dashboard trend. Fixed HS384/HS512 JWT verification, 4xx wallet error handling, concurrent duplicate serialization, and UTC outbox timestamps. |
| **Transaction Service** | 8085 | `payflow_transactions` | Implemented & Verified | Sequenced Kafka read model (`transaction_records`, `transaction_journey`), duplicate event deduplication, historical backfill V2, filtering/pagination, `/dashboard`, `/reconciliation`, `/timeline`, DLT error handler. Fixed HS384/HS512 JWT verification. |
| **Notification Service** | 8081 | `payflow_notifications` | Implemented & Verified | Kafka consumer (`payflow-notifications`), deduplication via `processed_payment_events`, retry/DLT (`payflow.payment.events.DLT`), inbox & read APIs. Added `PAYMENT_PENDING` / `PAYMENT_UNKNOWN` notifications and null guards. |
| **Insights Service** | 8082 | `payflow_insights` | Implemented & Verified | Kafka consumer (`payflow-transaction-insights-v1`), `/summary`, `/daily`, `/monthly`, `/yearly`, `/categories`, `/transactions`, spending limits, local fallback + optional Gemini API. Fixed `PaymentEventListener` SQL for MySQL & H2 compatibility. |
| **Compatibility API** | 8087 | none | Implemented & Verified | Stateless REST facade proxying `/api/auth/**`, `/api/users/**`, `/api/admin/users/**` to User Service. |
| **React Frontend** | 5173 / 3000 | — | Implemented & Verified | Integrated all screens (Auth, Dashboard, Wallet with HOLD + ledger, Send Money with PayRescue scenarios, Transactions with timeline & PayRescue reconcile button, Insights, Notifications, Profile, Admin). Fixed `SendMoney` `idemKey` reference bug. |

## 2. Classification Summary

- **Already implemented and working:** Core 6-service Maven/Docker layout, Flyway migrations (including legacy imports/backfill), double-entry wallet ledger, transactional outbox table, Kafka topic & DLT setup, React UI shell.
- **Fixed during stabilization:**
  - `JwtIdentity` in `payment-service` and `transaction-service` now verifies `HS256`, `HS384`, and `HS512` (fixing 401 failures caused by JJWT signing 56-byte secrets with `HS384`).
  - `UserSecurityConfig` now permits `/api/internal/**` (validated via `X-Internal-Token` in `UserController`).
  - `PaymentWorkflowService` and `PaymentOutboxPublisher` now write/query explicit UTC timestamps (`Timestamp.from(Instant)`) and all 6 services configure `SET time_zone = '+00:00'` on Hikari connections (fixing a 5.5-hour outbox delay on non-UTC Windows MySQL hosts).
  - `PaymentWorkflowService` properly handles 4xx wallet rejections (e.g., insufficient balance) and serializes concurrent duplicate retries per transaction ID.
  - `Insights` `PaymentEventListener` uses portable SQL with `FOR UPDATE` + `DuplicateKeyException` fallback.
  - `scripts/start-local.ps1` handles `java -version` stderr safely and falls back to the isolated workspace MySQL on port `3307` when port `3306` is not provisioned for PayFlow.
- **Remaining environment-specific limitation:** Docker is not installed on this Windows machine, so `docker compose up --build` and Testcontainers runs were not executed locally; runtime verification was performed against local MySQL 8.0 (`127.0.0.1:3307`), Apache Kafka KRaft (`127.0.0.1:29092`), all 7 Spring Boot processes, and Vite (`http://127.0.0.1:5173`).

## 3. Automated & Live Verification Results

- **Maven reactor build & tests (`mvn -B package`):** Passed across all 8 modules (`payflow` 2, `user-service` 2, `wallet-service` 5, `payment-service` 6, `transaction-service` 2, `notification-service` 1, `insights-service` 2 — 20 tests total, 0 failures/errors/skipped).
- **Frontend production build (`npm run build`):** Passed in 2.36s (`frontend/dist`).
- **Live E2E stack verification (`e2e_verify.ps1` via `http://127.0.0.1:5173`):** Passed across MySQL (`3307`), Kafka (`29092`), Compatibility API (`8087`), User (`8083`), Wallet (`8084`), Transaction (`8085`), Payment (`8086`), Notification (`8081`), Insights (`8082`), and Vite (`5173`), verifying:
  - Registration, login, profile update, phone lookup, and 403 cross-user wallet isolation.
  - Wallet deposit (`1000.00`) and insufficient-funds withdrawal rejection (`400`).
  - `IMMEDIATE_SUCCESS` transfer, idempotent retry returning the same `transactionId`, and `409 Conflict` on key reuse with modified amount.
  - `IMMEDIATE_FAILURE` releasing HOLD, `DECLINE_ONCE` recovering to `SUCCESS` via `/api/payments/{id}/retry`, and `NO_RESPONSE` retaining `150.00` in HOLD (`available=550.00`, `hold=150.00`, receiver `available=300.00`).
  - Outbox -> Kafka delivery to Transaction Service (6 rows, 6 timeline stages, 1 unresolved), Notification Service (6 sender / 2 receiver notifications), and Insights Service (`monthSpent=300.00`, `Food & Dining: 250.00`, `Transfers: 50.00`).
  - Double-entry wallet reconciliation (`0` unbalanced journals, `0` account mismatches).
