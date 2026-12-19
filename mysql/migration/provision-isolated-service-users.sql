-- Run once as MySQL root when upgrading an existing MySQL volume.
-- Change each password here to match the project's .env values before execution.
CREATE DATABASE IF NOT EXISTS payflow_users CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS payflow_wallets CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS payflow_transactions CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS payflow_payments CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS payflow_notifications CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS payflow_insights CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE USER IF NOT EXISTS 'payflow_user'@'%' IDENTIFIED BY 'payflow-user-local';
GRANT ALL PRIVILEGES ON payflow_users.* TO 'payflow_user'@'%';
CREATE USER IF NOT EXISTS 'payflow_user_migrator'@'%' IDENTIFIED BY 'payflow-user-migrator-local';
GRANT ALL PRIVILEGES ON payflow_users.* TO 'payflow_user_migrator'@'%';
GRANT SELECT ON payflow.* TO 'payflow_user_migrator'@'%';
CREATE USER IF NOT EXISTS 'payflow_wallet'@'%' IDENTIFIED BY 'payflow-wallet-local';
GRANT ALL PRIVILEGES ON payflow_wallets.* TO 'payflow_wallet'@'%';
CREATE USER IF NOT EXISTS 'payflow_wallet_migrator'@'%' IDENTIFIED BY 'payflow-wallet-migrator-local';
GRANT ALL PRIVILEGES ON payflow_wallets.* TO 'payflow_wallet_migrator'@'%';
GRANT SELECT ON payflow.* TO 'payflow_wallet_migrator'@'%';
CREATE USER IF NOT EXISTS 'payflow_transaction'@'%' IDENTIFIED BY 'payflow-transaction-local';
GRANT ALL PRIVILEGES ON payflow_transactions.* TO 'payflow_transaction'@'%';
CREATE USER IF NOT EXISTS 'payflow_transaction_migrator'@'%' IDENTIFIED BY 'payflow-transaction-migrator-local';
GRANT ALL PRIVILEGES ON payflow_transactions.* TO 'payflow_transaction_migrator'@'%';
GRANT SELECT ON payflow.* TO 'payflow_transaction_migrator'@'%';
CREATE USER IF NOT EXISTS 'payflow_payment'@'%' IDENTIFIED BY 'payflow-payment-local';
GRANT ALL PRIVILEGES ON payflow_payments.* TO 'payflow_payment'@'%';
CREATE USER IF NOT EXISTS 'payflow_payment_migrator'@'%' IDENTIFIED BY 'payflow-payment-migrator-local';
GRANT ALL PRIVILEGES ON payflow_payments.* TO 'payflow_payment_migrator'@'%';

CREATE USER IF NOT EXISTS 'payflow_notification'@'%' IDENTIFIED BY 'payflow-notification-local';
GRANT ALL PRIVILEGES ON payflow_notifications.* TO 'payflow_notification'@'%';
CREATE USER IF NOT EXISTS 'payflow_insights'@'%' IDENTIFIED BY 'payflow-insights-local';
GRANT ALL PRIVILEGES ON payflow_insights.* TO 'payflow_insights'@'%';

-- Remove the old shared app account's access to schemas it does not own.
REVOKE ALL PRIVILEGES ON payflow_notifications.* FROM 'payflow'@'%';
REVOKE ALL PRIVILEGES ON payflow_insights.* FROM 'payflow'@'%';
FLUSH PRIVILEGES;
