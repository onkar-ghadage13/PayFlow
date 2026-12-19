-- One-time historical import. The isolated migration credential can read payflow; the app credential cannot.
SET @legacy_payments_exist=(SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='payflow' AND table_name='payments');
SET @backfill_payments_sql=IF(@legacy_payments_exist>0,
 'INSERT IGNORE INTO payflow_transactions.transaction_records(transaction_id,event_id,event_type,sender_id,receiver_id,amount,status,description,occurred_at,schema_version) SELECT transaction_id,NULL,''HISTORICAL_BACKFILL'',sender_id,receiver_id,amount,status,description,created_at,1 FROM payflow.payments','SELECT 1');
PREPARE backfill_payments FROM @backfill_payments_sql; EXECUTE backfill_payments; DEALLOCATE PREPARE backfill_payments;
SET @legacy_journey_exist=(SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='payflow' AND table_name='journey_events');
SET @backfill_journey_sql=IF(@legacy_journey_exist>0,
 'INSERT INTO payflow_transactions.transaction_journey(transaction_id,stage,note,occurred_at) SELECT e.transaction_id,e.stage,e.note,e.occurred_at FROM payflow.journey_events e JOIN payflow_transactions.transaction_records t ON t.transaction_id=e.transaction_id WHERE NOT EXISTS (SELECT 1 FROM payflow_transactions.transaction_journey x WHERE x.transaction_id=e.transaction_id AND x.stage=e.stage AND x.occurred_at=e.occurred_at)','SELECT 1');
PREPARE backfill_journey FROM @backfill_journey_sql; EXECUTE backfill_journey; DEALLOCATE PREPARE backfill_journey;
