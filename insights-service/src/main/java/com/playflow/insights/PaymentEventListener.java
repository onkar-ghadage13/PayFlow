package com.playflow.insights;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class PaymentEventListener {
    private final JdbcTemplate jdbc;
    private final GeminiInsightsService gemini;

    public PaymentEventListener(JdbcTemplate jdbc, GeminiInsightsService gemini) {
        this.jdbc = jdbc;
        this.gemini = gemini;
    }

    @KafkaListener(topics = "${app.kafka.payment-topic}", groupId = "${spring.kafka.consumer.group-id:payflow-transaction-insights-v1}")
    @Transactional
    public void onPayment(PaymentEvent event) {
        if (event == null || event.eventId() == null || event.transactionId() == null) return;
        Instant occurredAt = event.occurredAt() == null ? Instant.now() : event.occurredAt();
        int claimed = jdbc.update(
                "INSERT IGNORE INTO processed_payment_events (consumer_name,event_id,processed_at) VALUES (?,?,CURRENT_TIMESTAMP(6))",
                "payflow-transaction-insights-v1", event.eventId());
        if (claimed == 0) return;

        String description = event.description() == null ? "Payment" : event.description();
        boolean finalSuccess = "PAYMENT_SUCCESS".equals(event.eventType()) || "PAYMENT_SUCCEEDED".equals(event.eventType());
        boolean self = event.senderId() != null && event.senderId().equals(event.receiverId());
        String category = self || description.toLowerCase().contains("wallet")
                ? "Wallet"
                : finalSuccess && "SUCCESS".equals(event.status()) ? gemini.classify(description) : "Transfers";
        long sequence = Math.max(0, event.eventSequence());

        List<Long> current = jdbc.queryForList(
                "SELECT event_sequence FROM insight_transactions WHERE transaction_id=? FOR UPDATE",
                Long.class, event.transactionId());
        if (current.isEmpty()) {
            try {
                jdbc.update(
                        "INSERT INTO insight_transactions (transaction_id,event_id,event_type,sender_id,receiver_id,amount,status,description,category,occurred_at,schema_version,event_sequence,correlation_id) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        event.transactionId(), event.eventId(), event.eventType(), event.senderId(), event.receiverId(),
                        event.amount(), event.status(), description, category, Timestamp.from(occurredAt),
                        event.schemaVersion(), sequence, event.correlationId());
            } catch (DuplicateKeyException concurrentInsert) {
                applyNewer(event, category, occurredAt, sequence);
            }
        } else if (sequence > current.get(0)) {
            applyNewer(event, category, occurredAt, sequence);
        }
    }

    private void applyNewer(PaymentEvent event, String category, Instant occurredAt, long sequence) {
        jdbc.update(
                "UPDATE insight_transactions SET event_id=?,event_type=?,status=?,category=?,occurred_at=?,schema_version=?,correlation_id=?,event_sequence=? WHERE transaction_id=? AND event_sequence<?",
                event.eventId(), event.eventType(), event.status(), category, Timestamp.from(occurredAt),
                event.schemaVersion(), event.correlationId(), sequence, event.transactionId(), sequence);
    }
}
