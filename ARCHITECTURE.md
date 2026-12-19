# PayFlow Architecture

PayFlow is a microservices-based digital wallet and payment platform designed around financial ledger correctness, idempotent payment execution, HOLD fund protection, transactional Kafka outbox publishing, and PayRescue payment recovery.

<img width="1418" height="461" alt="image" src="https://github.com/user-attachments/assets/c35167ab-9390-49a2-bb83-c0ca6ac9b422" />


## Microservices Overview

| Service | Port | Schema | Responsibilities |
|---|---:|---|---|
| **User Service** | 8083 | `payflow_users` | Registration, BCrypt password hashing, login, JWT issuance (`userId`, `role`), profile management, phone directory lookup, role-based admin access |
| **Wallet Service** | 8084 | `payflow_wallets` | Double-entry accounting ledger (`wallet_accounts`, `ledger_journals`, `ledger_entries`), `AVAILABLE` and `HOLD` accounts, `DEMO_SOURCE`, idempotent `reserve`, `settle`, `release`, `deposit`, `withdraw`, ledger balance reconciliation |
| **Payment Service** | 8086 | `payflow_payments` | Idempotent transfer orchestration (`(sender_id, idempotency_key)` + SHA-256 request hash), payment state machine, `MockPaymentGateway`, `PayRescueSweeper`, recovery decisions, transactional outbox (`payment_outbox`), wallet & dashboard API |
| **Transaction Service** | 8085 | `payflow_transactions` | Event-sourced transaction history & journey timeline read model (`transaction_records`, `transaction_journey`), sequence-ordered Kafka updates, event deduplication, historical legacy backfill |
| **Notification Service** | 8081 | `payflow_notifications` | Kafka consumer (`payflow-notifications`), deduplicated in-app notifications (`PAYMENT_SUCCESS`, `PAYMENT_FAILED`, `PAYMENT_PENDING`, `PAYMENT_UNKNOWN`, `PAYMENT_MANUAL_REVIEW`), read tracking |
| **Insights Service** | 8082 | `payflow_insights` | Kafka spending read model (`insight_transactions`), daily/monthly/yearly aggregates, spending limits (`insight_spending_limits`), local categorization & fallback, optional Gemini API insights |
| **Compatibility API** | 8087 | none | Stateless REST facade proxying `/api/auth/**`, `/api/users/**`, and `/api/admin/users/**` to User Service |
| **React Frontend** | 5173 / 3000 | — | React + Vite SPA routing auth/users to 8087, wallet/payments/dashboard to 8086, transaction history/timeline to 8085, notifications to 8081, insights to 8082 |

## End-to-End Payment & Event Flow

```text
React Frontend
   │
   ├─► Auth / Profile / Lookup ──► Compatibility API (8087) ──► User Service (8083) [payflow_users]
   │
   ├─► Transfer / Wallet / Recovery ──► Payment Service (8086) [payflow_payments]
   │       │
   │       ├─► Synchronous REST (X-Internal-Token) ──► Wallet Service (8084) [payflow_wallets]
   │       │       • Reserve: Debit Sender AVAILABLE, Credit System HOLD
   │       │       • Settle (explicit SUCCESS): Debit HOLD, Credit Receiver AVAILABLE
   │       │       • Release (explicit FAILED): Debit HOLD, Credit Sender AVAILABLE
   │       │
   │       ├─► MockPaymentGateway + PayRescueSweeper
   │       │       • UNKNOWN / PENDING keeps funds in HOLD and schedules enquiry
   │       │       • Deadline expiry moves UNKNOWN → MANUAL_REVIEW (never releases HOLD)
   │       │
   │       └─► Transactional Outbox (payment_outbox) ──► Kafka (`payflow.payment.events`, key = transactionId)
   │               ├──► Transaction Service (group: payflow-transaction-history-v1) ──► payflow_transactions
   │               ├──► Notification Service (group: payflow-notifications) ──► payflow_notifications
   │               └──► Insights Service (group: payflow-transaction-insights-v1) ──► payflow_insights
   │                    (Consumer retries 3x -> payflow.payment.events.DLT)
   │
   └─► History / Timeline / Notifications / Insights
           ├──► Transaction Service (8085)
           ├──► Notification Service (8081)
           └──► Insights Service (8082)
```

## Financial & Reliability Invariants

1. **Idempotency**: Every transfer and wallet mutation requires an `Idempotency-Key`. Payment Service enforces uniqueness on `(sender_id, idempotency_key)` and verifies the SHA-256 `request_hash` (`409 Conflict` on mismatch). Concurrent duplicates serialize per transaction ID.
2. **Double-Entry Accounting**: Every Wallet Service journal inserts paired `DEBIT` and `CREDIT` entries of identical `DECIMAL(19,2)` amount. `wallet_accounts` rows are locked in ascending account ID order (`SELECT ... FOR UPDATE`).
3. **HOLD Protection**: Reserved funds remain in `HOLD` while a payment is `PROCESSING`, `PENDING`, `UNKNOWN`, or `MANUAL_REVIEW`. Only explicit `FAILED` gateway confirmation releases funds back to `AVAILABLE`.
4. **Transactional Outbox & Idempotent Consumers**: Payment state, journey stage, and outbox rows commit in a single local transaction. `PaymentOutboxPublisher` polls pending rows and publishes to Kafka with exponential backoff. Each downstream consumer records `event_id` in `processed_payment_events` and ignores out-of-order sequences.
