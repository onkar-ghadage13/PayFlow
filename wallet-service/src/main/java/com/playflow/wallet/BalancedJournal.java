package com.playflow.wallet;

import java.math.BigDecimal;

public record BalancedJournal(BigDecimal debitTotal, BigDecimal creditTotal) {
    public BalancedJournal {
        if (debitTotal == null || creditTotal == null || debitTotal.signum() <= 0
                || debitTotal.compareTo(creditTotal) != 0) {
            throw new IllegalArgumentException("Every ledger journal must have equal positive debit and credit totals");
        }
    }
}
