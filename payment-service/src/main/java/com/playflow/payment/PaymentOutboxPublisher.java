package com.playflow.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PaymentOutboxPublisher {
    private final JdbcTemplate jdbc;
    private final KafkaTemplate<String, PaymentEvent> kafka;
    private final ObjectMapper json;
    private final String topic;

    PaymentOutboxPublisher(JdbcTemplate jdbc, KafkaTemplate<String, PaymentEvent> kafka, ObjectMapper json,
                           @Value("${app.kafka.payment-topic}") String topic) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.json = json;
        this.topic = topic;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:1000}")
    public void publish() {
        Timestamp now = Timestamp.from(Instant.now());
        List<String> ids = jdbc.queryForList(
                "SELECT event_id FROM payment_outbox WHERE status='PENDING' AND next_attempt_at<=? ORDER BY created_at LIMIT 25",
                String.class, now);
        for (String id : ids) publishOne(id, now);
    }

    private void publishOne(String id, Timestamp now) {
        var rows = jdbc.query(
                "SELECT transaction_id,payload,attempts FROM payment_outbox WHERE event_id=? AND status='PENDING' AND next_attempt_at<=?",
                (r, n) -> new Outbox(r.getString(1), r.getString(2), r.getInt(3)), id, now);
        if (rows.isEmpty()) return;
        Outbox o = rows.get(0);
        try {
            PaymentEvent e = json.readValue(o.payload(), PaymentEvent.class);
            kafka.send(topic, o.transactionId(), e).get(8, TimeUnit.SECONDS);
            jdbc.update("UPDATE payment_outbox SET status='PUBLISHED',published_at=?,last_error=NULL WHERE event_id=? AND status='PENDING'",
                    Timestamp.from(Instant.now()), id);
        } catch (Exception ex) {
            int tries = o.attempts() + 1;
            long delay = Math.min(300, 1L << Math.min(tries, 8));
            jdbc.update("UPDATE payment_outbox SET attempts=?,last_error=?,next_attempt_at=?,status=? WHERE event_id=? AND status='PENDING'",
                    tries, shorten(ex.getMessage()), Timestamp.from(Instant.now().plusSeconds(delay)),
                    tries >= 10 ? "FAILED" : "PENDING", id);
        }
    }

    private String shorten(String v) {
        if (v == null) return "Kafka publish failed";
        return v.length() > 950 ? v.substring(0, 950) : v;
    }

    private record Outbox(String transactionId, String payload, int attempts) {}
}
