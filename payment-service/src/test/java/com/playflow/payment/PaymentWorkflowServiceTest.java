package com.playflow.payment;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.playflow.payment.PaymentModels.PaymentView;
import com.playflow.payment.PaymentModels.TransferRequest;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;

class PaymentWorkflowServiceTest {
    private JdbcTemplate jdbc;
    private FakeServiceClients clients;
    private PaymentWorkflowService service;

    @BeforeEach
    void setUp() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:payment-" + System.nanoTime() + ";MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000");
        jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE payments(transaction_id VARCHAR(36) PRIMARY KEY,sender_id BIGINT,receiver_id BIGINT,amount DECIMAL(19,2),description VARCHAR(1000),category VARCHAR(80),operation_type VARCHAR(16),idempotency_key VARCHAR(100),request_hash CHAR(64),status VARCHAR(32),gateway_scenario VARCHAR(32),gateway_status VARCHAR(32),gateway_attempts INT,recovery_deadline TIMESTAMP,created_at TIMESTAMP,updated_at TIMESTAMP,event_sequence BIGINT,correlation_id VARCHAR(36),UNIQUE(sender_id,idempotency_key))");
        jdbc.execute("CREATE TABLE payment_journey(id BIGINT AUTO_INCREMENT PRIMARY KEY,transaction_id VARCHAR(36),event_id VARCHAR(36) UNIQUE,event_sequence BIGINT,stage VARCHAR(40),note VARCHAR(1000),occurred_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE recovery_decisions(id BIGINT AUTO_INCREMENT PRIMARY KEY,transaction_id VARCHAR(36),action VARCHAR(32),reason VARCHAR(1000),decided_by VARCHAR(120))");
        jdbc.execute("CREATE TABLE payment_outbox(event_id VARCHAR(36) PRIMARY KEY,transaction_id VARCHAR(36),event_type VARCHAR(40),payload JSON,status VARCHAR(16) DEFAULT 'PENDING',attempts INT DEFAULT 0,next_attempt_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,published_at TIMESTAMP,last_error VARCHAR(1000),created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        clients = new FakeServiceClients();
        service = new PaymentWorkflowService(jdbc, new DataSourceTransactionManager(source), clients,
                new MockPaymentGateway(180, 660), new ObjectMapper().findAndRegisterModules(), 600_000);
    }

    @Test
    void sameIdempotencyKeyReturnsTheOriginalPaymentAndDifferentBodyConflicts() {
        TransferRequest first = request("IMMEDIATE_SUCCESS");
        var created = service.transfer(1, first, "request-1");
        var duplicate = service.transfer(1, first, "request-1");
        assertEquals(created.transactionId(), duplicate.transactionId());
        assertEquals("SUCCESS", duplicate.status());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM payments", Integer.class));
        assertThrows(ResponseStatusException.class, () -> service.transfer(1,
                new TransferRequest(2L, new BigDecimal("12.01"), "demo", "IMMEDIATE_SUCCESS"), "request-1"));
    }

    @Test
    void concurrentDuplicateTransfersSettleOnceWithoutRacingGateway() throws Exception {
        TransferRequest req = request("IMMEDIATE_SUCCESS");
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<PaymentView> f1 = pool.submit(() -> { start.await(); return service.transfer(1, req, "concurrent-1"); });
            Future<PaymentView> f2 = pool.submit(() -> { start.await(); return service.transfer(1, req, "concurrent-1"); });
            start.countDown();
            PaymentView r1 = f1.get();
            PaymentView r2 = f2.get();
            assertEquals(r1.transactionId(), r2.transactionId());
            assertEquals("SUCCESS", r1.status());
            assertEquals("SUCCESS", r2.status());
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM payments", Integer.class));
            assertEquals(1, clients.settles.get());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void unknownGatewayResultPastDeadlineStaysHeldInManualReview() {
        var payment = service.transfer(1, request("NO_RESPONSE"), "request-unknown");
        assertEquals("UNKNOWN", payment.status());
        jdbc.update("UPDATE payments SET recovery_deadline=DATEADD('SECOND',-1,CURRENT_TIMESTAMP) WHERE transaction_id=?", payment.transactionId());
        service.sweep();
        assertEquals("MANUAL_REVIEW", service.get(payment.transactionId(), 1).status());
        assertEquals(0, clients.releases.get());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM recovery_decisions WHERE action='MANUAL_REVIEW'", Integer.class));
    }

    @Test
    void explicitGatewayFailureReleasesHoldExactlyOnce() {
        var payment = service.transfer(1, request("IMMEDIATE_FAILURE"), "request-failed");
        assertEquals("FAILED", payment.status());
        service.sweep();
        assertEquals(1, clients.releases.get());
    }

    @Test
    void declineOnceRetriesWithSameTransactionIdAndSettles() {
        var first = service.transfer(1, request("DECLINE_ONCE"), "request-decline-once");
        assertEquals("PROCESSING", first.status());
        assertEquals(0, clients.settles.get());
        service.sweep();
        var after = service.get(first.transactionId(), 1);
        assertEquals("SUCCESS", after.status());
        assertEquals(1, clients.settles.get());
        assertEquals(0, clients.releases.get());
    }

    @Test
    void walletRejectionOnInsufficientFundsFailsImmediatelyWithClientError() {
        clients.rejectWithInsufficientFunds = true;
        ResponseStatusException transferErr = assertThrows(ResponseStatusException.class,
                () -> service.transfer(1, request("IMMEDIATE_SUCCESS"), "request-low-bal"));
        assertEquals(HttpStatus.BAD_REQUEST, transferErr.getStatusCode());
        assertEquals("Insufficient available wallet balance", transferErr.getReason());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM payments WHERE status='FAILED'", Integer.class));

        ResponseStatusException withdrawErr = assertThrows(ResponseStatusException.class,
                () -> service.change(1, new BigDecimal("50.00"), false, "withdraw-low-bal"));
        assertEquals(HttpStatus.BAD_REQUEST, withdrawErr.getStatusCode());
        assertEquals("Insufficient available wallet balance", withdrawErr.getReason());
    }

    private TransferRequest request(String scenario) {
        return new TransferRequest(2L, new BigDecimal("10.00"), "demo transfer", scenario);
    }

    private static final class FakeServiceClients extends ServiceClients {
        private final AtomicInteger releases = new AtomicInteger();
        private final AtomicInteger settles = new AtomicInteger();
        private boolean rejectWithInsufficientFunds;

        private FakeServiceClients() { super("http://localhost", "http://localhost", "test"); }
        @Override boolean exists(long id) { return true; }
        @Override ServiceClients.WalletReply provision(long id) {
            return new ServiceClients.WalletReply(id, BigDecimal.ZERO, BigDecimal.ZERO, "INR", "ACTIVE");
        }
        @Override ServiceClients.WalletReply reserve(String tx, long from, long to, BigDecimal amount) {
            if (rejectWithInsufficientFunds) {
                throw HttpClientErrorException.create(HttpStatus.BAD_REQUEST, "Bad Request", HttpHeaders.EMPTY,
                        "{\"message\":\"Insufficient available wallet balance\"}".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
            }
            return provision(from);
        }
        @Override ServiceClients.WalletReply settle(String tx, long from, long to, BigDecimal amount) {
            settles.incrementAndGet();
            return provision(to);
        }
        @Override ServiceClients.WalletReply release(String tx, long from, long to, BigDecimal amount) {
            releases.incrementAndGet();
            return provision(from);
        }
        @Override ServiceClients.WalletReply change(String command, long userId, BigDecimal amount, boolean deposit) {
            if (!deposit && rejectWithInsufficientFunds) {
                throw HttpClientErrorException.create(HttpStatus.BAD_REQUEST, "Bad Request", HttpHeaders.EMPTY,
                        "{\"message\":\"Insufficient available wallet balance\"}".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
            }
            return provision(userId);
        }
    }
}
