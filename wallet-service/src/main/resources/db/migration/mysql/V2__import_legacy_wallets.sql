-- Copy wallet IDs, cached balances and old signed ledger rows after the backend schema is ready.
SET @legacy_wallets_exist = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='payflow' AND table_name='wallets');
SET @copy_wallets_sql = IF(@legacy_wallets_exist > 0,
  'INSERT IGNORE INTO payflow_wallets.wallet_accounts(id,owner_user_id,system_code,account_type,balance,currency,status) SELECT id,user_id,system_code,CASE WHEN system_code=''HOLD'' THEN ''HOLD'' WHEN system_code=''DEMO_SOURCE'' THEN ''DEMO_SOURCE'' WHEN system_code IS NULL THEN ''AVAILABLE'' ELSE ''LEGACY_CLEARING'' END,balance,currency,status FROM payflow.wallets',
  'SELECT 1');
PREPARE copy_wallet_accounts FROM @copy_wallets_sql;
EXECUTE copy_wallet_accounts;
DEALLOCATE PREPARE copy_wallet_accounts;

INSERT IGNORE INTO payflow_wallets.wallet_accounts(system_code,account_type,balance,currency,status)
VALUES ('HOLD','HOLD',0.00,'INR','ACTIVE'),('DEMO_SOURCE','DEMO_SOURCE',0.00,'INR','ACTIVE'),('LEGACY_CLEARING','LEGACY_CLEARING',0.00,'INR','ACTIVE');

SET @legacy_entries_exist = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='payflow' AND table_name='wallet_ledger');
SET @copy_journals_sql = IF(@legacy_entries_exist > 0,
  'INSERT IGNORE INTO payflow_wallets.ledger_journals(journal_id,command_id,operation,amount,created_at) SELECT transaction_id,CONCAT(''legacy:'',transaction_id),''LEGACY'',SUM(ABS(amount)),MIN(created_at) FROM payflow.wallet_ledger WHERE transaction_id IS NOT NULL GROUP BY transaction_id',
  'SELECT 1');
PREPARE copy_legacy_journals FROM @copy_journals_sql;
EXECUTE copy_legacy_journals;
DEALLOCATE PREPARE copy_legacy_journals;

SET @copy_orphan_journals_sql = IF(@legacy_entries_exist > 0,
  'INSERT IGNORE INTO payflow_wallets.ledger_journals(journal_id,command_id,operation,amount,created_at) SELECT CONCAT(''legacy-'',LPAD(id,29,''0'')),CONCAT(''legacy-entry:'',id),''LEGACY'',ABS(amount),created_at FROM payflow.wallet_ledger WHERE transaction_id IS NULL AND amount<>0',
  'SELECT 1');
PREPARE copy_orphan_journals FROM @copy_orphan_journals_sql;
EXECUTE copy_orphan_journals;
DEALLOCATE PREPARE copy_orphan_journals;

SET @copy_entries_sql = IF(@legacy_entries_exist > 0,
  'INSERT IGNORE INTO payflow_wallets.ledger_entries(id,journal_id,account_id,side,amount,legacy_entry_id,legacy_related_entry_id,created_at) SELECT id,COALESCE(transaction_id,CONCAT(''legacy-'',LPAD(id,29,''0''))),wallet_id,IF(amount<0,''DEBIT'',''CREDIT''),ABS(amount),id,related_entry_id,created_at FROM payflow.wallet_ledger WHERE amount<>0',
  'SELECT 1');
PREPARE copy_legacy_entries FROM @copy_entries_sql;
EXECUTE copy_legacy_entries;
DEALLOCATE PREPARE copy_legacy_entries;

-- Preserve any pre-existing imbalance explicitly in a clearing account; never alter a user's cached balance during migration.
INSERT INTO payflow_wallets.ledger_entries(journal_id,account_id,side,amount)
SELECT e.journal_id,c.id,IF(SUM(IF(e.side='CREDIT',e.amount,-e.amount))>0,'DEBIT','CREDIT'),
       ABS(SUM(IF(e.side='CREDIT',e.amount,-e.amount)))
FROM payflow_wallets.ledger_entries e
JOIN payflow_wallets.wallet_accounts c ON c.system_code='LEGACY_CLEARING'
GROUP BY e.journal_id,c.id
HAVING SUM(IF(e.side='CREDIT',e.amount,-e.amount))<>0;

UPDATE payflow_wallets.wallet_accounts c
SET c.balance=(SELECT COALESCE(SUM(IF(e.side='CREDIT',e.amount,-e.amount)),0)
               FROM payflow_wallets.ledger_entries e WHERE e.account_id=c.id)
WHERE c.system_code='LEGACY_CLEARING';
