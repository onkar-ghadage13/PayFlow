package com.playflow.service;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentRecoveryPolicyTest {
    @Test
    void keepsUnknownPaymentWaitingBeforeDeadline() {
        Instant now = Instant.parse("2026-12-18T00:00:00Z");

        assertFalse(PaymentRecoveryPolicy.unknownOutcomeNeedsManualReview(now.plusSeconds(1), now));
    }

    @Test
    void movesUnknownPaymentToReviewAtOrAfterDeadline() {
        Instant now = Instant.parse("2026-12-18T00:00:00Z");

        assertTrue(PaymentRecoveryPolicy.unknownOutcomeNeedsManualReview(now, now));
        assertTrue(PaymentRecoveryPolicy.unknownOutcomeNeedsManualReview(now.minusSeconds(1), now));
        assertFalse(PaymentRecoveryPolicy.unknownOutcomeNeedsManualReview(null, now));
    }
}
