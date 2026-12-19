package com.playflow.transaction;

import java.math.BigDecimal;
import java.time.Instant;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class TransactionEventListenerTest {
    @Test
    void duplicateAndOutOfOrderEventsKeepLatestStatusAndOneJourneyEntryPerEvent() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:transaction-events;MODE=MySQL;DB_CLOSE_DELAY=-1");
        JdbcTemplate jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE processed_payment_events(id BIGINT AUTO_INCREMENT PRIMARY KEY,consumer_name VARCHAR(100),event_id VARCHAR(36),processed_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,UNIQUE(consumer_name,event_id))");
        jdbc.execute("CREATE TABLE transaction_records(transaction_id VARCHAR(36) PRIMARY KEY,event_id VARCHAR(36),event_type VARCHAR(40),sender_id BIGINT,receiver_id BIGINT,amount DECIMAL(19,2),status VARCHAR(32),description VARCHAR(1000),occurred_at TIMESTAMP,schema_version INT,last_event_sequence BIGINT DEFAULT 0,correlation_id VARCHAR(36))");
        jdbc.execute("CREATE TABLE transaction_journey(id BIGINT AUTO_INCREMENT PRIMARY KEY,transaction_id VARCHAR(36),event_id VARCHAR(36) UNIQUE,event_sequence BIGINT,correlation_id VARCHAR(36),stage VARCHAR(40),note VARCHAR(1000),occurred_at TIMESTAMP)");
        TransactionEventListener listener = new TransactionEventListener(jdbc);
        PaymentEvent latest = new PaymentEvent("event-2", "tx-1", "PAYMENT_SUCCESS", Instant.now(),
                10L, 20L, new BigDecimal("12.00"), "SUCCESS", "demo", 1, 2, "tx-1");
        PaymentEvent older = new PaymentEvent("event-1", "tx-1", "PAYMENT_PROCESSING", Instant.now().minusSeconds(2),
                10L, 20L, new BigDecimal("12.00"), "PROCESSING", "demo", 1, 1, "tx-1");

        listener.onPayment(latest);
        listener.onPayment(latest);
        listener.onPayment(older);

        org.junit.jupiter.api.Assertions.assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM processed_payment_events", Integer.class));
        org.junit.jupiter.api.Assertions.assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM transaction_records", Integer.class));
        org.junit.jupiter.api.Assertions.assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM transaction_journey", Integer.class));
        org.junit.jupiter.api.Assertions.assertEquals("SUCCESS", jdbc.queryForObject("SELECT status FROM transaction_records WHERE transaction_id='tx-1'", String.class));
        org.junit.jupiter.api.Assertions.assertEquals(2L, jdbc.queryForObject("SELECT last_event_sequence FROM transaction_records WHERE transaction_id='tx-1'", Long.class));
    }
}
