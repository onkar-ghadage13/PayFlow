#!/bin/bash
set -eu

mysql --protocol=socket -uroot -p"${MYSQL_ROOT_PASSWORD}" <<SQL
CREATE DATABASE IF NOT EXISTS payflow_users CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS payflow_wallets CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS payflow_transactions CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS payflow_payments CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS payflow_notifications CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS payflow_insights CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS 'payflow_user'@'%' IDENTIFIED BY '${USER_DB_PASSWORD:-payflow-user-local}';
GRANT ALL PRIVILEGES ON payflow_users.* TO 'payflow_user'@'%';
CREATE USER IF NOT EXISTS 'payflow_user_migrator'@'%' IDENTIFIED BY '${USER_MIGRATION_DB_PASSWORD:-payflow-user-migrator-local}';
GRANT ALL PRIVILEGES ON payflow_users.* TO 'payflow_user_migrator'@'%';
GRANT SELECT ON payflow.* TO 'payflow_user_migrator'@'%';
CREATE USER IF NOT EXISTS 'payflow_wallet'@'%' IDENTIFIED BY '${WALLET_DB_PASSWORD:-payflow-wallet-local}';
GRANT ALL PRIVILEGES ON payflow_wallets.* TO 'payflow_wallet'@'%';
CREATE USER IF NOT EXISTS 'payflow_wallet_migrator'@'%' IDENTIFIED BY '${WALLET_MIGRATION_DB_PASSWORD:-payflow-wallet-migrator-local}';
GRANT ALL PRIVILEGES ON payflow_wallets.* TO 'payflow_wallet_migrator'@'%';
GRANT SELECT ON payflow.* TO 'payflow_wallet_migrator'@'%';
CREATE USER IF NOT EXISTS 'payflow_transaction'@'%' IDENTIFIED BY '${TRANSACTION_DB_PASSWORD:-payflow-transaction-local}';
GRANT ALL PRIVILEGES ON payflow_transactions.* TO 'payflow_transaction'@'%';
CREATE USER IF NOT EXISTS 'payflow_transaction_migrator'@'%' IDENTIFIED BY '${TRANSACTION_MIGRATION_DB_PASSWORD:-payflow-transaction-migrator-local}';
GRANT ALL PRIVILEGES ON payflow_transactions.* TO 'payflow_transaction_migrator'@'%';
GRANT SELECT ON payflow.* TO 'payflow_transaction_migrator'@'%';
CREATE USER IF NOT EXISTS 'payflow_payment'@'%' IDENTIFIED BY '${PAYMENT_DB_PASSWORD:-payflow-payment-local}';
GRANT ALL PRIVILEGES ON payflow_payments.* TO 'payflow_payment'@'%';
CREATE USER IF NOT EXISTS 'payflow_payment_migrator'@'%' IDENTIFIED BY '${PAYMENT_MIGRATION_DB_PASSWORD:-payflow-payment-migrator-local}';
GRANT ALL PRIVILEGES ON payflow_payments.* TO 'payflow_payment_migrator'@'%';
CREATE USER IF NOT EXISTS 'payflow_notification'@'%' IDENTIFIED BY '${NOTIFICATION_DB_PASSWORD:-payflow-notification-local}';
GRANT ALL PRIVILEGES ON payflow_notifications.* TO 'payflow_notification'@'%';
CREATE USER IF NOT EXISTS 'payflow_insights'@'%' IDENTIFIED BY '${INSIGHTS_DB_PASSWORD:-payflow-insights-local}';
GRANT ALL PRIVILEGES ON payflow_insights.* TO 'payflow_insights'@'%';
FLUSH PRIVILEGES;
SQL
