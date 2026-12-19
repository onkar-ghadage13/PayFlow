 
-- 1. Users (User Service -> payflow_users)
SELECT id, name, email, phone_number, role, kyc_status, created_at
FROM payflow_users.users
ORDER BY id DESC;

-- 2. Wallets & System HOLD/DEMO_SOURCE Accounts (Wallet Service -> payflow_wallets)
SELECT id, owner_user_id, system_code, account_type, balance, currency, status, created_at
FROM payflow_wallets.wallet_accounts
ORDER BY id;

-- 3. Double-Entry Ledger Check (Every journal must have Total Debit = Total Credit)
SELECT j.journal_id, j.operation, j.command_id, j.amount,
       SUM(CASE WHEN e.side = 'DEBIT' THEN e.amount ELSE 0 END) AS total_debit,
       SUM(CASE WHEN e.side = 'CREDIT' THEN e.amount ELSE 0 END) AS total_credit,
       j.created_at
FROM payflow_wallets.ledger_journals j
JOIN payflow_wallets.ledger_entries e ON e.journal_id = j.journal_id
GROUP BY j.journal_id, j.operation, j.command_id, j.amount, j.created_at
ORDER BY j.created_at DESC
LIMIT 50;

-- 4. Payments, Idempotency & PayRescue State (Payment Service -> payflow_payments)
SELECT transaction_id, sender_id, receiver_id, amount, operation_type,
       status, gateway_scenario, gateway_status, idempotency_key,
       recovery_deadline, created_at
FROM payflow_payments.payments
ORDER BY created_at DESC
LIMIT 50;

-- 5. Transactional Outbox Status (Payment Service -> payflow_payments)
SELECT event_id, transaction_id, event_type, status, attempts,
       next_attempt_at, published_at, last_error
FROM payflow_payments.payment_outbox
ORDER BY created_at DESC
LIMIT 50;

-- 6. Kafka Read Model: Transaction History & Journey (Transaction Service -> payflow_transactions)
SELECT transaction_id, sender_id, receiver_id, amount, status,
       event_type, last_event_sequence, occurred_at
FROM payflow_transactions.transaction_records
ORDER BY occurred_at DESC
LIMIT 50;

SELECT transaction_id, event_sequence, stage, note, occurred_at
FROM payflow_transactions.transaction_journey
ORDER BY occurred_at DESC, event_sequence ASC
LIMIT 100;

-- 7. Notifications Inbox (Notification Service -> payflow_notifications)
SELECT id, user_id, message, transaction_id, is_read, created_at
FROM payflow_notifications.notifications
ORDER BY created_at DESC
LIMIT 50;

-- 8. Spending Insights & Limits (Insights Service -> payflow_insights)
SELECT transaction_id, sender_id, receiver_id, amount, status, category, description, occurred_at
FROM payflow_insights.insight_transactions
ORDER BY occurred_at DESC
LIMIT 50;

SELECT user_id, daily_limit, monthly_limit, updated_at
FROM payflow_insights.insight_spending_limits;
