package com.playflow.insights;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class InsightsEventListenerTest {
    @Test
    void deduplicatesEventsAndIgnoresOutOfOrderUpdates() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:insights-events-" + System.nanoTime() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        JdbcTemplate jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE insight_transactions (transaction_id VARCHAR(36) PRIMARY KEY, event_id VARCHAR(36) NOT NULL, event_type VARCHAR(40) NOT NULL, sender_id BIGINT NOT NULL, receiver_id BIGINT NOT NULL, amount DECIMAL(19,2) NOT NULL, status VARCHAR(32) NOT NULL, description VARCHAR(1000) NOT NULL, category VARCHAR(80) NOT NULL, occurred_at TIMESTAMP NOT NULL, schema_version INT NOT NULL, event_sequence BIGINT NOT NULL DEFAULT 0, correlation_id VARCHAR(36))");
        jdbc.execute("CREATE TABLE processed_payment_events (consumer_name VARCHAR(80) NOT NULL, event_id VARCHAR(36) NOT NULL, processed_at TIMESTAMP NOT NULL, PRIMARY KEY (consumer_name, event_id))");

        GeminiInsightsService gemini = new GeminiInsightsService("", "unused", new ObjectMapper());
        PaymentEventListener listener = new PaymentEventListener(jdbc, gemini);

        PaymentEvent newer = new PaymentEvent("evt-2", "tx-1", "PAYMENT_SUCCESS", Instant.now(),
                1L, 2L, new BigDecimal("120.00"), "SUCCESS", "Dinner", 1, 5, "tx-1");
        PaymentEvent older = new PaymentEvent("evt-1", "tx-1", "PAYMENT_PROCESSING", Instant.now().minusSeconds(5),
                1L, 2L, new BigDecimal("120.00"), "PROCESSING", "Dinner", 1, 2, "tx-1");

        listener.onPayment(newer);
        listener.onPayment(newer);
        listener.onPayment(older);

        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM processed_payment_events", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM insight_transactions", Integer.class));
        assertEquals("SUCCESS", jdbc.queryForObject("SELECT status FROM insight_transactions WHERE transaction_id='tx-1'", String.class));
        assertEquals("Food & Dining", jdbc.queryForObject("SELECT category FROM insight_transactions WHERE transaction_id='tx-1'", String.class));
        assertEquals(5L, jdbc.queryForObject("SELECT event_sequence FROM insight_transactions WHERE transaction_id='tx-1'", Long.class));
    }
}
