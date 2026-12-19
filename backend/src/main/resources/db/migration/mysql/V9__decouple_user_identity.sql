-- User Service owns credentials and identities in payflow_users. Keep the legacy users
-- table intact as a migration archive, but remove runtime foreign-key coupling.
ALTER TABLE wallets DROP FOREIGN KEY fk_wallet_user;
ALTER TABLE spending_limits DROP FOREIGN KEY fk_spending_limits_user;
ALTER TABLE notifications DROP FOREIGN KEY fk_notification_user;
