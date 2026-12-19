ALTER TABLE insight_transactions ADD COLUMN event_sequence BIGINT NOT NULL DEFAULT 0;
ALTER TABLE insight_transactions ADD COLUMN correlation_id VARCHAR(36) NULL;
