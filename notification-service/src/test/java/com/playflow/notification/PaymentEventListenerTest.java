package com.playflow.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:notif-test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.hikari.connection-init-sql=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.kafka.listener.auto-startup=false",
        "app.jwt.secret=test-jwt-secret-must-be-at-least-32-characters-long"
})
class PaymentEventListenerTest {
    @Autowired
    private PaymentEventListener listener;

    @Autowired
    private NotificationRepository notifications;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void deduplicatesEventsAndCreatesAppropriateNotifications() {
        jdbc.execute("CREATE TABLE IF NOT EXISTS processed_payment_events (consumer_name VARCHAR(80) NOT NULL, event_id VARCHAR(36) NOT NULL, processed_at TIMESTAMP NOT NULL, PRIMARY KEY (consumer_name, event_id))");
        PaymentEvent success = new PaymentEvent("evt-1", "tx-1", "PAYMENT_SUCCESS", Instant.now(),
                10L, 20L, new BigDecimal("250.00"), "SUCCESS", "Lunch", 1, 3, "tx-1");

        listener.onPayment(success);
        listener.onPayment(success); // duplicate Kafka delivery

        assertEquals(1, notifications.findByUserIdOrderByCreatedAtDesc(10L).size());
        assertEquals(1, notifications.findByUserIdOrderByCreatedAtDesc(20L).size());

        PaymentEvent pending = new PaymentEvent("evt-2", "tx-2", "PAYMENT_PENDING", Instant.now(),
                10L, 20L, new BigDecimal("500.00"), "PENDING", "Rent", 1, 2, "tx-2");
        listener.onPayment(pending);
        assertEquals(2, notifications.findByUserIdOrderByCreatedAtDesc(10L).size());

        PaymentEvent failed = new PaymentEvent("evt-3", "tx-3", "PAYMENT_FAILED", Instant.now(),
                10L, 20L, new BigDecimal("100.00"), "FAILED", "Gateway decline", 1, 4, "tx-3");
        listener.onPayment(failed);
        assertEquals(3, notifications.findByUserIdOrderByCreatedAtDesc(10L).size());
    }
}
