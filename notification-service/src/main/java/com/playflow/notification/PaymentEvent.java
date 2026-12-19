package com.playflow.notification;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentEvent(String eventId, String transactionId, String eventType, Instant occurredAt,
                           Long senderId, Long receiverId, BigDecimal amount, String status,
                           String description, int schemaVersion, long eventSequence, String correlationId) {}
