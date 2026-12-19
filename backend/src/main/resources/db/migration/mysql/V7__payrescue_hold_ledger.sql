ALTER TABLE wallets
    MODIFY COLUMN user_id BIGINT NULL,
    ADD COLUMN system_code VARCHAR(32) NULL,
    ADD CONSTRAINT uk_wallet_system_code UNIQUE (system_code);

INSERT INTO wallets (user_id, balance, currency, status, system_code)
VALUES (NULL, 0.00, 'INR', 'ACTIVE', 'HOLD'),
       (NULL, 0.00, 'INR', 'ACTIVE', 'DEMO_SOURCE');

CREATE TABLE wallet_ledger (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    wallet_id BIGINT NOT NULL,
    transaction_id VARCHAR(36) NULL,
    entry_type VARCHAR(32) NOT NULL,
    amount DECIMAL(19,2) NOT NULL,
    related_entry_id BIGINT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    CONSTRAINT fk_ledger_wallet FOREIGN KEY (wallet_id) REFERENCES wallets(id),
    CONSTRAINT fk_ledger_related FOREIGN KEY (related_entry_id) REFERENCES wallet_ledger(id),
    CONSTRAINT uk_ledger_related UNIQUE (related_entry_id),
    CONSTRAINT ck_ledger_nonzero CHECK (amount <> 0),
    INDEX idx_ledger_wallet_time (wallet_id, created_at),
    INDEX idx_ledger_transaction (transaction_id)
);

INSERT INTO wallet_ledger (wallet_id, transaction_id, entry_type, amount, created_at)
SELECT id, NULL, 'OPENING', balance, CURRENT_TIMESTAMP(6)
FROM wallets
WHERE balance <> 0;

ALTER TABLE payments
    ADD COLUMN gateway_scenario VARCHAR(32) NOT NULL DEFAULT 'IMMEDIATE_SUCCESS',
    ADD COLUMN gateway_status VARCHAR(32) NOT NULL DEFAULT 'NOT_USED',
    ADD COLUMN gateway_attempts INT NOT NULL DEFAULT 0,
    ADD COLUMN ledger_required BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN recovery_deadline TIMESTAMP(6) NULL;

ALTER TABLE payments
    DROP INDEX idempotency_key,
    ADD CONSTRAINT uk_payments_sender_idempotency UNIQUE (sender_id, idempotency_key);

CREATE TABLE recovery_decisions (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    transaction_id VARCHAR(36) NOT NULL,
    action VARCHAR(32) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    decided_by VARCHAR(120) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    INDEX idx_recovery_transaction_time (transaction_id, created_at)
);
