# PayFlow API Documentation

All authenticated endpoints require `Authorization: Bearer <JWT>`. Internal service-to-service endpoints require `X-Internal-Token: <PAYFLOW_INTERNAL_TOKEN>`.

---

## 1. User Service (`8083`) & Compatibility API (`8087`)

| Method | Path | Auth | Description |
|---|---|---|---|
| `POST` | `/api/auth/register` | Public | Register a new user (`name`, `email`, `password`, `phoneNumber`). Returns JWT and user view. |
| `POST` | `/api/auth/login` | Public | Authenticate with `email` and `password`. Returns JWT (`userId`, `role`) and user view. |
| `GET` | `/api/users/me` | JWT | Get current authenticated user profile. |
| `PUT` | `/api/users/me` | JWT | Update current user's display name. |
| `GET` | `/api/users/lookup?query=<phone>` | JWT | Look up recipient by 10-digit Indian phone number (creates local demo recipient if unmatched). |
| `GET` | `/api/admin/users` | JWT (`ADMIN`) | List all users. |
| `PUT` | `/api/admin/users/{userId}/role?role=USER\|ADMIN` | JWT (`ADMIN`) | Update user role (protects last admin). |

---

## 2. Wallet Service (`8084` – Internal Service API)

| Method | Path | Auth | Description |
|---|---|---|---|
| `POST` | `/internal/wallets/provision` | `X-Internal-Token` | Ensure `AVAILABLE` wallet account exists for `userId`. |
| `GET` | `/internal/wallets/users/{userId}` | `X-Internal-Token` | Return available balance and active `holdBalance`. |
| `GET` | `/internal/wallets/users/{userId}/ledger` | `X-Internal-Token` | Return immutable double-entry ledger postings for user. |
| `POST` | `/internal/wallets/change` | `X-Internal-Token` | Idempotent `DEPOSIT` or `WITHDRAW` (`commandId`, `userId`, `amount`, `deposit`). |
| `POST` | `/internal/wallets/reserve` | `X-Internal-Token` | Idempotent transfer reserve (`AVAILABLE` → `HOLD`). |
| `POST` | `/internal/wallets/settle` | `X-Internal-Token` | Idempotent settlement (`HOLD` → receiver `AVAILABLE`, requires `confirmedStatus=SUCCESS`). |
| `POST` | `/internal/wallets/release` | `X-Internal-Token` | Idempotent release (`HOLD` → sender `AVAILABLE`, requires `confirmedStatus=FAILED`). |
| `GET` | `/internal/wallets/reconciliation` | `X-Internal-Token` | Verify every journal balances (`debits = credits`) and every account matches its ledger sum. |

---

## 3. Payment Service (`8086`)

| Method | Path | Auth | Description |
|---|---|---|---|
| `POST` | `/api/payments` / `/api/payments/transfer` | JWT + `Idempotency-Key` | Execute idempotent wallet-to-wallet transfer (`receiverId`, `amount`, `description`, `gatewayScenario`). |
| `GET` | `/api/payments/user/{userId}` | JWT | List payments owned by caller. |
| `GET` | `/api/payments/{paymentId}` / `/api/payments/status/{paymentId}` | JWT | Get payment status and details. |
| `POST` | `/api/payments/{paymentId}/retry` | JWT | Trigger PayRescue enquiry/recovery for an unresolved payment. |
| `GET` | `/api/payments/{paymentId}/reconciliation` | JWT | Return payment state, PayRescue recovery decision, and journey timeline. |
| `GET` | `/api/transactions/{paymentId}/events` | JWT | Return payment journey stages directly from Payment Service. |
| `GET` | `/api/transactions/{paymentId}/recovery` | JWT | Return PayRescue recovery guidance for a payment. |
| `GET` | `/api/wallet/{userId}` | JWT | Return wallet `balance` and `holdBalance`. |
| `GET` | `/api/wallet/ledger` | JWT | Return current user's double-entry ledger entries. |
| `POST` | `/api/wallet/deposit` | JWT + `Idempotency-Key` | Simulated wallet top-up. |
| `POST` | `/api/wallet/withdraw` | JWT + `Idempotency-Key` | Simulated wallet withdrawal. |
| `GET` | `/api/dashboard` | JWT | Return wallet summary, counts, recent transactions, monthly spend, and 6-month trend. |
| `GET` | `/api/admin/payments` | JWT (`ADMIN`) | List recent platform payments. |
| `GET` | `/api/admin/reconciliation` | JWT (`ADMIN`) | Cross-check wallet ledger balances, journey completeness, and outbox failures. |

---

## 4. Transaction Service (`8085`)

| Method | Path | Auth | Description |
|---|---|---|---|
| `GET` | `/api/transactions` | JWT | List user's transaction history (optional `status`, `type=sent\|received`, `page`, `size`). |
| `GET` | `/api/transactions/{transactionId}` | JWT | Get transaction details from read model. |
| `GET` | `/api/transactions/{transactionId}/journey` / `/timeline` | JWT | Get ordered lifecycle timeline events. |
| `GET` | `/api/transactions/dashboard` | JWT | Get transaction counts and recent activity from read model. |
| `GET` | `/api/transactions/reconciliation` | JWT | List unresolved/non-terminal transactions in read model. |

---

## 5. Notification Service (`8081`)

| Method | Path | Auth | Description |
|---|---|---|---|
| `GET` | `/api/notifications` | JWT | List user's notifications newest first. |
| `PUT` | `/api/notifications/{notificationId}/read` | JWT | Mark one notification read. |
| `PUT` | `/api/notifications/read-all` | JWT | Mark all unread notifications read. |

---

## 6. Insights Service (`8082`)

| Method | Path | Auth | Description |
|---|---|---|---|
| `GET` | `/api/insights/summary?period=day\|month\|year` | JWT | Spending summary, category totals, daily/monthly budget status, 7-day trend, and AI/local insight. |
| `GET` | `/api/insights/daily` | JWT | Daily spending summary shortcut. |
| `GET` | `/api/insights/monthly` | JWT | Monthly spending summary shortcut. |
| `GET` | `/api/insights/yearly` | JWT | Yearly spending summary shortcut. |
| `GET` | `/api/insights/categories?period=day\|month\|year` | JWT | Category spending breakdown. |
| `GET` | `/api/insights/transactions` | JWT | Categorized transaction read model. |
| `GET` / `PUT` | `/api/users/me/spending-limits` | JWT | Read or update daily and monthly spending limits. |
