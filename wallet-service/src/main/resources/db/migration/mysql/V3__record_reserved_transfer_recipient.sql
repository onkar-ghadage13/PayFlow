-- Preserve the actual transfer recipient separately from the HOLD account receiving the reserve leg.
ALTER TABLE ledger_journals ADD COLUMN receiver_account_id BIGINT NULL AFTER target_account_id;
