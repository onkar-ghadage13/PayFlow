CREATE TABLE payments (
 transaction_id VARCHAR(36) NOT NULL PRIMARY KEY,
 sender_id BIGINT NOT NULL,receiver_id BIGINT NOT NULL,amount DECIMAL(19,2) NOT NULL,
 description VARCHAR(1000) NOT NULL,category VARCHAR(80) NOT NULL,
 operation_type VARCHAR(16) NOT NULL DEFAULT 'TRANSFER',
 idempotency_key VARCHAR(100) NOT NULL,request_hash CHAR(64) NOT NULL,
 status VARCHAR(32) NOT NULL,gateway_scenario VARCHAR(32) NOT NULL,gateway_status VARCHAR(32) NOT NULL,
 gateway_attempts INT NOT NULL DEFAULT 0,recovery_deadline TIMESTAMP(6) NOT NULL,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 event_sequence BIGINT NOT NULL DEFAULT 0,
 correlation_id VARCHAR(36) NOT NULL,
 UNIQUE KEY uk_payment_sender_key(sender_id,idempotency_key),
 INDEX idx_payment_recovery(status,recovery_deadline),INDEX idx_payment_users(sender_id,created_at),INDEX idx_payment_receiver(receiver_id,created_at)
);
CREATE TABLE payment_journey (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,transaction_id VARCHAR(36) NOT NULL,event_id VARCHAR(36) NOT NULL,
 event_sequence BIGINT NOT NULL,stage VARCHAR(40) NOT NULL,note VARCHAR(1000) NOT NULL,occurred_at TIMESTAMP(6) NOT NULL,
 UNIQUE KEY uk_payment_journey_event(event_id),INDEX idx_payment_journey_sequence(transaction_id,event_sequence),
 CONSTRAINT fk_payment_journey_payment FOREIGN KEY(transaction_id) REFERENCES payments(transaction_id)
);
CREATE TABLE recovery_decisions (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,transaction_id VARCHAR(36) NOT NULL,action VARCHAR(32) NOT NULL,
 reason VARCHAR(1000) NOT NULL,decided_by VARCHAR(120) NOT NULL,created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 INDEX idx_recovery_decision(transaction_id,created_at)
);
CREATE TABLE payment_outbox (
 event_id VARCHAR(36) NOT NULL PRIMARY KEY,transaction_id VARCHAR(36) NOT NULL,event_type VARCHAR(40) NOT NULL,payload JSON NOT NULL,
 status VARCHAR(16) NOT NULL DEFAULT 'PENDING',attempts INT NOT NULL DEFAULT 0,next_attempt_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 published_at TIMESTAMP(6) NULL,last_error VARCHAR(1000) NULL,created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 INDEX idx_payment_outbox_ready(status,next_attempt_at),INDEX idx_payment_outbox_tx(transaction_id)
);
