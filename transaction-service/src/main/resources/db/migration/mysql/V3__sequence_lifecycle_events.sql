ALTER TABLE transaction_records ADD COLUMN last_event_sequence BIGINT NOT NULL DEFAULT 0;
ALTER TABLE transaction_records ADD COLUMN correlation_id VARCHAR(36) NULL;
ALTER TABLE transaction_journey ADD COLUMN event_id VARCHAR(36) NULL;
ALTER TABLE transaction_journey ADD COLUMN event_sequence BIGINT NOT NULL DEFAULT 0;
ALTER TABLE transaction_journey ADD COLUMN correlation_id VARCHAR(36) NULL;
ALTER TABLE transaction_journey ADD UNIQUE KEY uk_transaction_journey_event(event_id);
