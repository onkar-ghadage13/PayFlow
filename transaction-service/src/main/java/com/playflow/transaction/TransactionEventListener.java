package com.playflow.transaction;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class TransactionEventListener {
    private final JdbcTemplate jdbc;
    public TransactionEventListener(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @KafkaListener(topics = "${app.kafka.payment-topic:payflow.payment.events}", groupId = "${spring.kafka.consumer.group-id:payflow-transaction-history-v1}")
    @Transactional
    public void onPayment(PaymentEvent event) {
        if (event == null || event.eventId() == null || event.transactionId() == null) return;
        int inserted = jdbc.update("INSERT IGNORE INTO processed_payment_events(consumer_name,event_id,processed_at) VALUES ('payflow-transaction-history-v1',?,CURRENT_TIMESTAMP(6))", event.eventId());
        if (inserted == 0) return;
        Instant at = event.occurredAt() == null ? Instant.now() : event.occurredAt();
        String description = event.description() == null ? "Payment" : event.description();
        long sequence = Math.max(0, event.eventSequence());
        List<Long> current = jdbc.queryForList("SELECT last_event_sequence FROM transaction_records WHERE transaction_id=? FOR UPDATE", Long.class, event.transactionId());
        if (current.isEmpty()) {
            try {
                jdbc.update("INSERT INTO transaction_records(transaction_id,event_id,event_type,sender_id,receiver_id,amount,status,description,occurred_at,schema_version,last_event_sequence,correlation_id) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                        event.transactionId(), event.eventId(), event.eventType(), event.senderId(), event.receiverId(), event.amount(), event.status(), description,
                        Timestamp.from(at), event.schemaVersion(), sequence, event.correlationId());
            } catch (DuplicateKeyException concurrentInsert) {
                applyNewerState(event, description, at, sequence);
            }
        } else if (sequence > current.get(0)) {
            applyNewerState(event, description, at, sequence);
        }
        jdbc.update("INSERT IGNORE INTO transaction_journey(transaction_id,event_id,event_sequence,correlation_id,stage,note,occurred_at) VALUES (?,?,?,?,?,?,?)",
                event.transactionId(), event.eventId(), sequence, event.correlationId(), event.eventType(), "Payment event: " + event.eventType() + " (" + event.status() + ")", Timestamp.from(at));
    }

    private void applyNewerState(PaymentEvent event, String description, Instant at, long sequence) {
        jdbc.update("UPDATE transaction_records SET event_id=?,event_type=?,status=?,description=?,occurred_at=?,schema_version=?,correlation_id=?,last_event_sequence=? WHERE transaction_id=? AND last_event_sequence<?",
                event.eventId(), event.eventType(), event.status(), description, Timestamp.from(at), event.schemaVersion(),
                event.correlationId(), sequence, event.transactionId(), sequence);
    }
}
