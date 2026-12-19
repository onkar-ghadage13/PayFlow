CREATE TABLE wallet_accounts (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_user_id BIGINT NULL UNIQUE,
    system_code VARCHAR(32) NULL UNIQUE,
    account_type VARCHAR(32) NOT NULL,
    balance DECIMAL(19,2) NOT NULL DEFAULT 0.00,
    currency CHAR(3) NOT NULL DEFAULT 'INR',
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CHECK (account_type IN ('AVAILABLE', 'HOLD', 'DEMO_SOURCE', 'LEGACY_CLEARING'))
);

CREATE TABLE ledger_journals (
    journal_id VARCHAR(36) NOT NULL PRIMARY KEY,
    command_id VARCHAR(100) NOT NULL,
    operation VARCHAR(24) NOT NULL,
    amount DECIMAL(19,2) NOT NULL,
    source_account_id BIGINT NULL,
    target_account_id BIGINT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE KEY uk_journal_operation_command (operation, command_id),
    INDEX idx_journal_command (command_id)
);

CREATE TABLE ledger_entries (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    journal_id VARCHAR(36) NOT NULL,
    account_id BIGINT NOT NULL,
    side VARCHAR(6) NOT NULL,
    amount DECIMAL(19,2) NOT NULL,
    legacy_entry_id BIGINT NULL UNIQUE,
    legacy_related_entry_id BIGINT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_entry_journal FOREIGN KEY (journal_id) REFERENCES ledger_journals(journal_id),
    CONSTRAINT fk_entry_account FOREIGN KEY (account_id) REFERENCES wallet_accounts(id),
    CHECK (side IN ('DEBIT', 'CREDIT')),
    CHECK (amount > 0),
    INDEX idx_entry_account (account_id, created_at)
);

