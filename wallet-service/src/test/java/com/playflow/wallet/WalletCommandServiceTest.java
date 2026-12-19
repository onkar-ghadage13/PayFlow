package com.playflow.wallet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

class WalletCommandServiceTest {
    private WalletCommandService wallets;
    private JdbcTemplate jdbc;
    private TransactionTemplate transactions;

    @BeforeEach
    void prepareSchema() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:wallet-" + System.nanoTime() + ";MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000");
        dataSource.setUser("sa");
        jdbc = new JdbcTemplate(dataSource);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        wallets = new WalletCommandService(jdbc);
        jdbc.execute("CREATE TABLE wallet_accounts (id BIGINT AUTO_INCREMENT PRIMARY KEY, owner_user_id BIGINT UNIQUE, system_code VARCHAR(32) UNIQUE, account_type VARCHAR(32) NOT NULL, balance DECIMAL(19,2) NOT NULL DEFAULT 0, currency CHAR(3) NOT NULL DEFAULT 'INR', status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE')");
        jdbc.execute("CREATE TABLE ledger_journals (journal_id VARCHAR(36) PRIMARY KEY, command_id VARCHAR(100) NOT NULL, operation VARCHAR(24) NOT NULL, amount DECIMAL(19,2) NOT NULL, source_account_id BIGINT, target_account_id BIGINT, receiver_account_id BIGINT, created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, CONSTRAINT uk_journal_operation_command UNIQUE(operation,command_id))");
        jdbc.execute("CREATE TABLE ledger_entries (id BIGINT AUTO_INCREMENT PRIMARY KEY, journal_id VARCHAR(36) NOT NULL, account_id BIGINT NOT NULL, side VARCHAR(6) NOT NULL, amount DECIMAL(19,2) NOT NULL, legacy_entry_id BIGINT UNIQUE, legacy_related_entry_id BIGINT, created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO wallet_accounts(system_code,account_type,balance) VALUES ('HOLD','HOLD',0),('DEMO_SOURCE','DEMO_SOURCE',0),('LEGACY_CLEARING','LEGACY_CLEARING',0)");
    }

    @Test
    void reserveSettlementAndDuplicateCommandsPreserveBalancedLedger() {
        inTransaction(() -> wallets.provision(101L));
        inTransaction(() -> wallets.provision(202L));
        inTransaction(() -> wallets.change(new WalletCommandService.ChangeCommand("deposit-1", 101L, money("100.00"), true)));
        var transfer = new WalletCommandService.TransferCommand("payment-1", 101L, 202L, money("35.00"));
        var reserved = inTransaction(() -> wallets.reserve(transfer));
        assertEquals(money("65.00"), reserved.balance());
        assertEquals(money("35.00"), reserved.holdBalance());
        assertEquals(money("65.00"), inTransaction(() -> wallets.reserve(transfer)).balance());
        assertThrows(ResponseStatusException.class, () -> inTransaction(() -> wallets.reserve(
                new WalletCommandService.TransferCommand("payment-1", 101L, 303L, money("35.00")))));
        assertThrows(ResponseStatusException.class, () -> inTransaction(() -> wallets.release(
                new WalletCommandService.ResolutionCommand("payment-1", 101L, 202L, money("35.00"), "UNKNOWN"))));
        assertThrows(ResponseStatusException.class, () -> inTransaction(() -> wallets.settle(
                new WalletCommandService.ResolutionCommand("payment-1", 101L, 202L, money("35.00"), "FAILED"))));
        var success = new WalletCommandService.ResolutionCommand("payment-1", 101L, 202L, money("35.00"), "SUCCESS");
        assertEquals(money("35.00"), inTransaction(() -> wallets.settle(success)).balance());
        assertEquals(money("35.00"), inTransaction(() -> wallets.settle(success)).balance());
        assertEquals(money("0.00"), inTransaction(() -> wallets.balance(101L)).holdBalance());
        assertEquals(2, inTransaction(() -> wallets.ledger(101L)).size());
        assertEquals(0, inTransaction(() -> wallets.reconcile()).unbalancedJournals().size());
        assertEquals(0, inTransaction(() -> wallets.reconcile()).accountMismatches().size());
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM ledger_journals", Integer.class));
    }

    @Test
    void releaseRequiresExplicitFailureAndIsIdempotent() {
        inTransaction(() -> wallets.provision(301L));
        inTransaction(() -> wallets.provision(302L));
        inTransaction(() -> wallets.change(new WalletCommandService.ChangeCommand("deposit-2", 301L, money("80.00"), true)));
        inTransaction(() -> wallets.reserve(new WalletCommandService.TransferCommand("payment-2", 301L, 302L, money("40.00"))));
        var unknown = new WalletCommandService.ResolutionCommand("payment-2", 301L, 302L, money("40.00"), "UNKNOWN");
        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> inTransaction(() -> wallets.release(unknown)));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals(money("40.00"), inTransaction(() -> wallets.balance(301L)).balance());
        assertEquals(money("40.00"), inTransaction(() -> wallets.balance(301L)).holdBalance());
        var failed = new WalletCommandService.ResolutionCommand("payment-2", 301L, 302L, money("40.00"), "FAILED");
        var released = inTransaction(() -> wallets.release(failed));
        assertEquals(money("80.00"), released.balance());
        assertEquals(money("0.00"), released.holdBalance());
        assertEquals(money("80.00"), inTransaction(() -> wallets.release(failed)).balance());
        assertEquals(0, inTransaction(() -> wallets.reconcile()).unbalancedJournals().size());
        assertEquals(0, inTransaction(() -> wallets.reconcile()).accountMismatches().size());
    }

    @Test
    void concurrentWithdrawalsCannotOverdrawAvailableFunds() throws Exception {
        inTransaction(() -> wallets.provision(401L));
        inTransaction(() -> wallets.change(new WalletCommandService.ChangeCommand("deposit-3", 401L, money("100.00"), true)));
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> first = pool.submit(() -> withdrawAfter(start, "withdraw-a"));
            Future<Boolean> second = pool.submit(() -> withdrawAfter(start, "withdraw-b"));
            start.countDown();
            int successes = (first.get() ? 1 : 0) + (second.get() ? 1 : 0);
            assertEquals(1, successes);
            assertEquals(money("20.00"), inTransaction(() -> wallets.balance(401L)).balance());
            assertEquals(0, inTransaction(() -> wallets.reconcile()).unbalancedJournals().size());
            assertEquals(0, inTransaction(() -> wallets.reconcile()).accountMismatches().size());
        } finally {
            pool.shutdownNow();
        }
    }

    private boolean withdrawAfter(CountDownLatch start, String commandId) throws Exception {
        start.await();
        try {
            inTransaction(() -> wallets.change(new WalletCommandService.ChangeCommand(commandId, 401L, money("80.00"), false)));
            return true;
        } catch (ResponseStatusException insufficient) {
            return false;
        }
    }

    private <T> T inTransaction(Supplier<T> work) { return transactions.execute(status -> work.get()); }
    private BigDecimal money(String value) { return new BigDecimal(value); }
}
