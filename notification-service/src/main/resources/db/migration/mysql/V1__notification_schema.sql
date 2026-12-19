CREATE TABLE notifications (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    message VARCHAR(300) NOT NULL,
    transaction_id VARCHAR(36) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    INDEX idx_notifications_user_created (user_id, created_at DESC),
    INDEX idx_notifications_transaction (transaction_id)
);

CREATE TABLE processed_payment_events (
    consumer_name VARCHAR(80) NOT NULL,
    event_id VARCHAR(36) NOT NULL,
    processed_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (consumer_name, event_id)
);
