package com.playflow.wallet;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class BalancedJournalTest {
    @Test
    void acceptsEqualPositiveDebitAndCreditTotals() {
        assertDoesNotThrow(() -> new BalancedJournal(new BigDecimal("125.00"), new BigDecimal("125.00")));
    }

    @Test
    void rejectsUnbalancedOrEmptyJournal() {
        assertThrows(IllegalArgumentException.class,
                () -> new BalancedJournal(new BigDecimal("125.00"), new BigDecimal("124.99")));
        assertThrows(IllegalArgumentException.class,
                () -> new BalancedJournal(BigDecimal.ZERO, BigDecimal.ZERO));
    }
}
