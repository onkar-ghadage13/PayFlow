package com.playflow.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class PaymentModels {
    private PaymentModels() {}

    public record TransferRequest(Long receiverId, BigDecimal amount, String description, String gatewayScenario) {}
    public record PaymentView(String transactionId, Long senderId, Long receiverId, BigDecimal amount, String status,
                              String description, String category, Instant createdAt, String gatewayStatus) {}
    public record JourneyView(String stage, String note, Instant occurredAt) {}
    public record RecoveryView(String transactionId, String failureReason, String action, String recommendation, boolean automated) {}
    public record PaymentReconciliationView(PaymentView payment, RecoveryView recovery, List<JourneyView> journey) {}
    public record WalletView(Long userId, BigDecimal balance, BigDecimal holdBalance, String currency, String status) {}
    public record LedgerEntryView(String journalId, String commandId, String operation, String side, BigDecimal amount, Instant createdAt) {}
    public record ChangeRequest(BigDecimal amount) {}
    public record DashboardView(WalletView wallet, long transactionCount, long successCount, long failedCount,
                                long pendingCount, List<PaymentView> recentTransactions, BigDecimal monthSpent,
                                List<TrendPoint> monthTrend) {}
    public record TrendPoint(String month, BigDecimal amount) {}
}
