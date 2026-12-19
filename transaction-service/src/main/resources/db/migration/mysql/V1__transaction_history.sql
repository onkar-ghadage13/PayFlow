CREATE TABLE transaction_records (
 transaction_id VARCHAR(36) NOT NULL PRIMARY KEY,event_id VARCHAR(36) NULL,event_type VARCHAR(40) NOT NULL DEFAULT 'HISTORICAL_BACKFILL',
 sender_id BIGINT NOT NULL,receiver_id BIGINT NOT NULL,amount DECIMAL(19,2) NOT NULL,status VARCHAR(32) NOT NULL,
 description VARCHAR(1000) NOT NULL,occurred_at TIMESTAMP(6) NOT NULL,schema_version INT NOT NULL DEFAULT 1,
 INDEX idx_transaction_user_time(sender_id,occurred_at),INDEX idx_transaction_receiver_time(receiver_id,occurred_at)
);
CREATE TABLE transaction_journey (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,transaction_id VARCHAR(36) NOT NULL,stage VARCHAR(32) NOT NULL,note VARCHAR(1000) NOT NULL,occurred_at TIMESTAMP(6) NOT NULL,
 INDEX idx_transaction_journey(transaction_id,occurred_at),CONSTRAINT fk_transaction_journey_record FOREIGN KEY(transaction_id) REFERENCES transaction_records(transaction_id)
);
CREATE TABLE processed_payment_events (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,consumer_name VARCHAR(100) NOT NULL,event_id VARCHAR(36) NOT NULL,processed_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 UNIQUE KEY uk_transaction_processed_event(consumer_name,event_id)
);
