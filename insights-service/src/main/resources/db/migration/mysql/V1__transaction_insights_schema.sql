CREATE TABLE insight_transactions (
    transaction_id VARCHAR(36) NOT NULL PRIMARY KEY,
    event_id VARCHAR(36) NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    sender_id BIGINT NOT NULL,
    receiver_id BIGINT NOT NULL,
    amount DECIMAL(19,2) NOT NULL,
    status VARCHAR(32) NOT NULL,
    description VARCHAR(1000) NOT NULL,
    category VARCHAR(80) NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL,
    schema_version INT NOT NULL,
    INDEX idx_insight_sender_period (sender_id, status, occurred_at),
    INDEX idx_insight_receiver_period (receiver_id, status, occurred_at)
);

CREATE TABLE insight_spending_limits (
    user_id BIGINT NOT NULL PRIMARY KEY,
    daily_limit DECIMAL(19,2) NOT NULL DEFAULT 5000.00,
    monthly_limit DECIMAL(19,2) NOT NULL DEFAULT 50000.00,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
);

CREATE TABLE processed_payment_events (
    consumer_name VARCHAR(80) NOT NULL,
    event_id VARCHAR(36) NOT NULL,
    processed_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (consumer_name, event_id)
);
