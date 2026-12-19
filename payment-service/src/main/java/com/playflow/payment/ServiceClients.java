package com.playflow.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

@Component
class ServiceClients {
    private final RestClient wallet;
    private final RestClient user;
    private final String token;

    ServiceClients(@Value("${app.wallet-service.url}") String walletUrl,
                   @Value("${app.user-service.url}") String userUrl,
                   @Value("${app.internal-token}") String token) {
        this.wallet = RestClient.builder().baseUrl(walletUrl).build();
        this.user = RestClient.builder().baseUrl(userUrl).build();
        this.token = token;
    }

    WalletReply provision(long id) {
        return wallet.post().uri("/internal/wallets/provision").header("X-Internal-Token", token)
                .body(new UserId(id)).retrieve().body(WalletReply.class);
    }

    WalletReply balance(long id) {
        return wallet.get().uri("/internal/wallets/users/{id}", id).header("X-Internal-Token", token)
                .retrieve().body(WalletReply.class);
    }

    List<LedgerReply> ledger(long id) {
        return wallet.get().uri("/internal/wallets/users/{id}/ledger", id).header("X-Internal-Token", token)
                .retrieve().body(new ParameterizedTypeReference<>() {});
    }

    WalletReply reserve(String tx, long from, long to, BigDecimal amount) {
        return wallet.post().uri("/internal/wallets/reserve").header("X-Internal-Token", token)
                .body(new Reserve(tx, from, to, amount)).retrieve().body(WalletReply.class);
    }

    WalletReply settle(String tx, long from, long to, BigDecimal amount) {
        return wallet.post().uri("/internal/wallets/settle").header("X-Internal-Token", token)
                .body(new Resolve(tx, from, to, amount, "SUCCESS")).retrieve().body(WalletReply.class);
    }

    WalletReply release(String tx, long from, long to, BigDecimal amount) {
        return wallet.post().uri("/internal/wallets/release").header("X-Internal-Token", token)
                .body(new Resolve(tx, from, to, amount, "FAILED")).retrieve().body(WalletReply.class);
    }

    WalletReply change(String command, long userId, BigDecimal amount, boolean deposit) {
        return wallet.post().uri("/internal/wallets/change").header("X-Internal-Token", token)
                .body(new Change(command, userId, amount, deposit)).retrieve().body(WalletReply.class);
    }

    WalletReconciliation reconciliation() {
        return wallet.get().uri("/internal/wallets/reconciliation").header("X-Internal-Token", token)
                .retrieve().body(WalletReconciliation.class);
    }

    boolean exists(long id) {
        try {
            return Boolean.TRUE.equals(user.get().uri("/api/internal/users/exists/{id}", id)
                    .header("X-Internal-Token", token).retrieve().body(Boolean.class));
        } catch (HttpClientErrorException.NotFound missing) {
            return false;
        }
    }

    record UserId(Long userId) {}
    record Reserve(String transactionId, Long senderId, Long receiverId, BigDecimal amount) {}
    record Resolve(String transactionId, Long senderId, Long receiverId, BigDecimal amount, String confirmedStatus) {}
    record Change(String commandId, Long userId, BigDecimal amount, boolean deposit) {}
    record WalletReply(Long userId, BigDecimal balance, BigDecimal holdBalance, String currency, String status) {}
    record LedgerReply(String journalId, String commandId, String operation, String side, BigDecimal amount, Instant createdAt) {}
    record WalletReconciliation(Object unbalancedJournals, Object accountMismatches, int walletsChecked) {}
}
