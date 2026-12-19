package com.playflow.notification;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;

@Component
public class PaymentEventListener {
    private final NotificationRepository notifications;
    private final JdbcTemplate jdbc;
    public PaymentEventListener(NotificationRepository notifications, JdbcTemplate jdbc) { this.notifications = notifications; this.jdbc = jdbc; }

    @KafkaListener(topics = "${app.kafka.payment-topic}", groupId = "payflow-notifications")
    @Transactional
    public void onPayment(PaymentEvent event) {
        if (event == null || event.eventId() == null || event.transactionId() == null) return;
        int claimed = jdbc.update("INSERT IGNORE INTO processed_payment_events (consumer_name,event_id,processed_at) VALUES (?,?,?)",
                "payflow-notifications", event.eventId(), Instant.now());
        if (claimed == 0) return;
        Instant createdAt = event.occurredAt() == null ? Instant.now() : event.occurredAt();
        String description = event.description() == null ? "Payment" : event.description();
        boolean self = event.senderId() != null && event.senderId().equals(event.receiverId());
        boolean successEvent = "PAYMENT_SUCCESS".equals(event.eventType()) || "PAYMENT_SUCCEEDED".equals(event.eventType());
        boolean failureEvent = "PAYMENT_FAILED".equals(event.eventType());
        boolean reviewEvent = "PAYMENT_MANUAL_REVIEW".equals(event.eventType());
        boolean pendingEvent = "PAYMENT_PENDING".equals(event.eventType()) || "PAYMENT_UNKNOWN".equals(event.eventType());
        if (successEvent && "SUCCESS".equals(event.status())) {
            if (self) {
                String action = description.toLowerCase().contains("withdraw") ? "withdrawn from" : "added to";
                save(event.senderId(), "₹" + event.amount().toPlainString() + " " + action + " your wallet", event, createdAt);
            } else {
                save(event.senderId(), "You sent ₹" + event.amount().toPlainString() + " successfully", event, createdAt);
                save(event.receiverId(), "You received ₹" + event.amount().toPlainString(), event, createdAt);
            }
        } else if (failureEvent && "FAILED".equals(event.status())) {
            save(event.senderId(), "Payment of ₹" + event.amount().toPlainString() + " failed: " + description, event, createdAt);
        } else if ("PAYMENT_REVERSED".equals(event.eventType()) && "REVERSED".equals(event.status())) {
            save(event.senderId(), "₹" + event.amount().toPlainString()
                    + " returned to your wallet after the transfer was reversed", event, createdAt);
        } else if (reviewEvent && "MANUAL_REVIEW".equals(event.status())) {
            save(event.senderId(), "Your payment needs a manual review. Reference " + event.transactionId(), event, createdAt);
        } else if (pendingEvent && ("PENDING".equals(event.status()) || "UNKNOWN".equals(event.status()))) {
            save(event.senderId(), "Payment of ₹" + event.amount().toPlainString()
                    + " is pending confirmation (funds remain protected in HOLD)", event, createdAt);
        }
    }

    private void save(Long userId, String message, PaymentEvent event, Instant createdAt) {
        if (userId == null) return;
        if (notifications.existsByTransactionIdAndUserIdAndMessage(event.transactionId(), userId, message)) return;
        NotificationRecord record = new NotificationRecord(userId, message, event.transactionId(), createdAt);
        notifications.save(record);
    }
}
