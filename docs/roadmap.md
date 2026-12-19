# PayFlow feature status and next steps

## Product idea

PayFlow demonstrates a wallet platform that makes payment state safe to retry and easier to understand. Payment Service coordinates a transfer; Wallet Service applies balanced, idempotent ledger commands; Kafka distributes committed lifecycle events to transaction history, spending insights, and notifications. PayRescue keeps funds in HOLD while the mock gateway result is uncertain. An unresolved result goes to MANUAL_REVIEW; only explicit FAILED confirmation releases funds.

## Implemented service structure

1. **User Service** — registration, login/JWT, profiles, USER/ADMIN roles and phone lookup.
2. **Wallet Service** — available and HOLD accounts, debit/credit journals, demo top-ups/withdrawals, reserve/settle/release, concurrency locking and reconciliation.
3. **Payment/Transfer Service** — database-backed idempotency, mock gateway, lifecycle state machine, PayRescue sweep, recovery decisions, transactional outbox, admin payment/reconciliation endpoints.
4. **Transaction Service** — event-sequenced transaction and journey read models, duplicate event handling, historical legacy backfill.
5. **Notification Service** — Kafka consumer and in-app notifications with processed-event deduplication.
6. **Insights Service** — Kafka read model, daily/monthly/yearly spending, limits, local fallback and optional Gemini classification/suggestions.

The port-8087 compatibility API contains no wallet/payment persistence. The React client routes payment and wallet commands to Payment Service and history/journey reads to Transaction Service. Each domain service has its own MySQL schema and Flyway migrations. Migration credentials are separate from runtime credentials; User, Wallet, and Transaction migrators have read access to the legacy schema only for imports.

## Kafka flow

```text
Payment Service state change + outbox row (same DB transaction)
                    |
               Kafka topic
         key = transactionId
          /        |         \
Transaction   Insights   Notification
 history      spending      inbox
```

Events carry `eventId`, transaction ID, event type, occurred-at time, sender/receiver, amount, status, description, schema version, per-transaction sequence, and correlation ID. Consumers have independent group IDs, deduplicate event IDs, and update independently. Payment responses do not wait for analytics or notification writes. A stopped consumer should catch up after restart; this needs Docker/Kafka runtime verification.

## Payment safety

- `(sender_id, idempotency_key)` is unique. The request hash rejects a changed body with the same key.
- Wallet journal commands are idempotent by operation ID; each journal has equal debits and credits.
- Available funds cannot go below zero. Accounts are locked in stable ID order.
- Wallet settle requires confirmed SUCCESS. HOLD release requires confirmed FAILED.
- UNKNOWN stays held; deadline expiry only marks MANUAL_REVIEW.
- The mock gateway never contacts an actual bank or UPI provider.

## Verification still required

- Docker Compose startup and healthy status for all services.
- Fresh and existing MySQL volume migrations, including legacy ID preservation and transaction backfill.
- Kafka consumer stop/restart, duplicate/replay, and dead-letter checks.
- Full-stack lifecycle: register two users, top up, transfer, retry same idempotency key, confirm history/insights/notifications, and test explicit failure vs UNKNOWN timeout.
- Keep MySQL/Kafka integration results separate from H2 unit-test results; the runtime checks are not verified in environments without Docker.
