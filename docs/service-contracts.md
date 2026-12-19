# PayFlow Service and Event Contracts

This document defines the contracts for the six domain services. The port-8087 compatibility API owns no payment, wallet, or transaction tables; it delegates identity/profile operations to User Service. Payment Service ensures the user's wallet exists through Wallet Service before serving wallet data. The React app routes payment commands to Payment Service and history reads to Transaction Service.

## Service ownership

| Service | Route ownership | Persistent data owned |
| --- | --- | --- |
| User | `/api/auth/**`, `/api/users/**`, user/admin profile operations (compatibility facade on 8087) | users, credentials and roles in `payflow_users` |
| Wallet | internal wallet command API on 8084; frontend balance/actions are served through Payment Service | wallet accounts, ledger journals and entries in `payflow_wallets` |
| Payment/Transfer | `/api/payments/**`, `/api/wallet/**`, `/api/dashboard`, recovery and admin payment/reconciliation reads on 8086 | payments, idempotency, journey, recovery decisions, transactional outbox in `payflow_payments` |
| Transaction | `/api/transactions/**` on 8085 | transaction history and journey read model in `payflow_transactions` |
| Insights | `/api/insights/**`, `/api/users/me/spending-limits` on 8082 | spending read model, limits and aggregates in `payflow_insights` |
| Notification | `/api/notifications/**` on 8081 | user notification inbox and processed event IDs in `payflow_notifications` |

User Service runs on port `8083` and owns `payflow_users`. Its Flyway migration imports existing IDs and password hashes from the legacy `payflow.users` table. For an existing Docker MySQL volume, provision the restricted app/migration accounts with `mysql/migration/provision-isolated-service-users.sql` before starting it. The migration account can read the old schema for this one-time copy; the running User Service datasource account can access only `payflow_users`.

Notification API implemented on port `8081`:

- `GET /api/notifications` — current user's inbox, newest first.
- `PUT /api/notifications/{notificationId}/read` — mark one owned notification read.
- `PUT /api/notifications/read-all` — mark the current user's unread notifications read.

These endpoints validate the signed JWT and use its `userId` claim. Log in again after upgrading so the browser receives a token with that claim.

Transaction Service APIs implemented on port `8085`:

- `GET /api/transactions` — current user's history.
- `GET /api/transactions/{id}` — owned transaction detail.
- `GET /api/transactions/{id}/journey` — sequenced lifecycle timeline.

Insights APIs implemented on port `8082`:

- `GET /api/insights/transactions` — current user's Kafka-fed transaction read model.
- `GET /api/insights/summary?period=day|month|year` — period aggregates and spending suggestion.
- `GET|PUT /api/users/me/spending-limits` — read/update daily and monthly limits owned by the Insights schema.

The consumer group `payflow-transaction-history-v1` feeds `payflow_transactions`; `payflow-transaction-insights-v1` feeds `payflow_insights`; `payflow-notifications` creates notifications. All receive lifecycle events from Payment Service. Consumers are eventually consistent. Transaction Service imports legacy payment/journey history via its Flyway backfill migration.

Each service owns its schema and Flyway migrations. IDs in events refer to service IDs; consumers must not query another service's tables directly.

## HTTP conventions

- JSON over REST. Authenticated calls use `Authorization: Bearer <JWT>`.
- Payment creation requires `Idempotency-Key`. Repeating a key with the same user and request returns the original payment; a changed body with the same key returns `409 Conflict`.
- Clients should read the service response's `message`/`detail` field; Spring's exception response shape can differ slightly by service.
- Return `401` for missing/invalid authentication, `403` for forbidden operations, `404` when a caller may not learn whether a protected resource exists, and `422`/`400` for invalid business input.
- Wallet commands are synchronous, ledger-backed commands. Kafka is not used to debit or credit a wallet.

## Kafka event contract

Topic: `payflow.payment.events`  
Record key: `transactionId`  
Encoding: JSON  
Schema version: integer, initially `1`.

```json
{
  "eventId": "7ac2ee65-fb08-4218-9e43-b12f5f85a115",
  "transactionId": "38a4c1d1-767e-4f3d-a819-353e0f224d75",
  "eventType": "PAYMENT_SUCCESS",
  "occurredAt": "2026-12-17T10:30:00Z",
  "senderId": 12,
  "receiverId": 18,
  "amount": 250.00,
  "status": "SUCCESS",
  "description": "Lunch",
  "schemaVersion": 1,
  "eventSequence": 6,
  "correlationId": "38a4c1d1-767e-4f3d-a819-353e0f224d75"
}
```

Payment Service publishes sequenced lifecycle events such as `PAYMENT_CREATED`, `FUNDS_RESERVED`, `PAYMENT_PROCESSING`, `PAYMENT_PENDING`, `PAYMENT_UNKNOWN`, `PAYMENT_MANUAL_REVIEW`, `FUNDS_SETTLED`, `FUNDS_RELEASED`, `PAYMENT_SUCCESS`, and `PAYMENT_FAILED`. Events describe committed state changes; they are not wallet commands. Independent consumer groups each receive their own copy:

- `payflow-transaction-history-v1`: upsert transaction state and preserve every journey stage in sequence.
- `payflow-transaction-insights-v1`: upsert the spending read model and categorize successful outgoing transfers.
- `payflow-notifications`: create deduplicated sender/receiver notifications.

Consumers deduplicate by `eventId`. For the same `transactionId`, Kafka partition ordering is preserved by using that ID as the record key. Events are published from a transactional outbox in the payment schema; publisher retries are bounded and operationally visible. Consumer failures retry a bounded number of times, then go to `payflow.payment.events.DLT` for review/replay.

## Wallet and payment safety rules

- Store money as decimal amounts with two fraction digits; never use floating-point values for ledger calculations.
- A wallet ledger is append-only. Corrections add compensating entries; they do not edit prior entries.
- Lock sender, receiver and HOLD wallet rows in ascending wallet ID order.
- Wallet reserve/settle/reverse commands are idempotent by `transactionId`.
- A transfer cannot debit below the available balance.
- A gateway timeout is simulated in this project. It is not evidence of a real bank/UPI failure and must not be treated as a production refund rule.
