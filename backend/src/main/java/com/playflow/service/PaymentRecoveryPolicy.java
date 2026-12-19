package com.playflow.service;

import java.time.Instant;

/** Pure recovery rules that can be checked without a database or payment provider. */
final class PaymentRecoveryPolicy {
    private PaymentRecoveryPolicy() {}

    static boolean unknownOutcomeNeedsManualReview(Instant deadline, Instant now) {
        return deadline != null && !now.isBefore(deadline);
    }
}
