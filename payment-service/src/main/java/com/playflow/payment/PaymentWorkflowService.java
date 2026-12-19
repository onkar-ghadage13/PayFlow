package com.playflow.payment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.playflow.payment.PaymentModels.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PaymentWorkflowService {
    private static final Set<String> ACTIVE_STATUSES = Set.of(
            "CREATED", "RESERVATION_PENDING", "PROCESSING", "PENDING",
            "UNKNOWN", "MANUAL_REVIEW", "SETTLEMENT_PENDING", "RELEASE_PENDING"
    );

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ServiceClients clients;
    private final MockPaymentGateway gateway;
    private final ObjectMapper json;
    private final long timeoutMs;
    private final ConcurrentHashMap<String, ReentrantLock> locks = new ConcurrentHashMap<>();

    private static final RowMapper<Row> ROW = (r, n) -> new Row(
            r.getString("transaction_id"),
            r.getLong("sender_id"),
            r.getLong("receiver_id"),
            r.getBigDecimal("amount"),
            r.getString("description"),
            r.getString("category"),
            r.getString("operation_type"),
            r.getString("status"),
            r.getString("gateway_scenario"),
            r.getString("gateway_status"),
            r.getInt("gateway_attempts"),
            r.getTimestamp("created_at").toInstant(),
            r.getTimestamp("recovery_deadline").toInstant(),
            r.getLong("event_sequence"),
            r.getString("correlation_id"),
            r.getString("request_hash")
    );

    public PaymentWorkflowService(JdbcTemplate jdbc, PlatformTransactionManager tm, ServiceClients clients,
                                  MockPaymentGateway gateway, ObjectMapper json,
                                  @Value("${app.payrescue.timeout-ms:600000}") long timeoutMs) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(tm);
        this.clients = clients;
        this.gateway = gateway;
        this.json = json;
        this.timeoutMs = timeoutMs;
    }

    public PaymentView transfer(long sender, TransferRequest request, String key) {
        if (key == null || key.isBlank() || key.length() > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid Idempotency-Key header is required");
        if (request == null || request.receiverId() == null || request.receiverId() == sender)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose another user as recipient");
        BigDecimal amount = amount(request.amount());
        String description = request.description() == null || request.description().isBlank()
                ? "Money transfer" : request.description().trim();
        if (description.length() > 1000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Description is too long");
        String scenario;
        try {
            scenario = gateway.normalize(request.gatewayScenario());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
        if (!clients.exists(sender) || !clients.exists(request.receiverId()))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Sender or recipient account not found");

        String hash = hash(request.receiverId() + "|" + amount.toPlainString() + "|" + description + "|" + scenario);
        final String id = UUID.nameUUIDFromBytes((sender + ":" + key).getBytes(StandardCharsets.UTF_8)).toString();

        try {
            tx.executeWithoutResult(s -> {
                Row existing = bySenderKey(sender, key, false);
                if (existing != null) {
                    if (!constantTime(existing.requestHash(), hash))
                        throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key was already used for a different payment");
                    return;
                }
                Instant created = Instant.now();
                jdbc.update("INSERT INTO payments(transaction_id,sender_id,receiver_id,amount,description,category,operation_type,idempotency_key,request_hash,status,gateway_scenario,gateway_status,gateway_attempts,recovery_deadline,created_at,updated_at,event_sequence,correlation_id) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        id, sender, request.receiverId(), amount, description, classify(description), "TRANSFER",
                        key, hash, "CREATED", scenario, "NOT_SUBMITTED", 0,
                        created.plusMillis(timeoutMs), created, created, 0, id);
                emitLocked(id, "PAYMENT_CREATED", "Payment request accepted; no wallet funds have moved yet.");
            });
        } catch (DuplicateKeyException duplicate) {
            Row existing = bySenderKey(sender, key, false);
            if (existing == null || !constantTime(existing.requestHash(), hash))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key was already used for a different payment");
        }

        Row row = byId(id, false);
        if (!terminal(row.status())) advance(id);
        return view(byId(id, false));
    }

    public PaymentView retry(String id, long user) {
        Row p = byId(id, false);
        if (p.sender() != user && p.receiver() != user)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found");
        if (!terminal(p.status())) advance(id);
        return view(byId(id, false));
    }

    public PaymentView get(String id, long user) {
        Row p = byId(id, false);
        if (p.sender() != user && p.receiver() != user)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found");
        return view(p);
    }

    public List<PaymentView> list(long user) {
        return jdbc.query("SELECT * FROM payments WHERE sender_id=? OR receiver_id=? ORDER BY created_at DESC LIMIT 200",
                ROW, user, user).stream().map(this::view).toList();
    }

    public List<PaymentView> adminList() {
        return jdbc.query("SELECT * FROM payments ORDER BY created_at DESC LIMIT 200", ROW)
                .stream().map(this::view).toList();
    }

    public ReconciliationReport reconcile() {
        ServiceClients.WalletReconciliation wallet = clients.reconciliation();
        int unbalanced = collectionSize(wallet.unbalancedJournals()), mismatches = collectionSize(wallet.accountMismatches());
        List<ReconciliationIssue> issues = new ArrayList<>();
        if (unbalanced > 0) issues.add(new ReconciliationIssue("UNBALANCED_WALLET_JOURNALS", unbalanced + " wallet journals have unequal debit and credit totals."));
        if (mismatches > 0) issues.add(new ReconciliationIssue("WALLET_LEDGER_MISMATCH", mismatches + " wallet account balances differ from their ledger totals."));
        Integer terminalGaps = jdbc.queryForObject("SELECT COUNT(*) FROM payments p WHERE (p.status='SUCCESS' AND NOT EXISTS (SELECT 1 FROM payment_journey j WHERE j.transaction_id=p.transaction_id AND j.stage='PAYMENT_SUCCESS')) OR (p.status='FAILED' AND NOT EXISTS (SELECT 1 FROM payment_journey j WHERE j.transaction_id=p.transaction_id AND j.stage='PAYMENT_FAILED'))", Integer.class);
        if (terminalGaps != null && terminalGaps > 0)
            issues.add(new ReconciliationIssue("PAYMENT_JOURNEY_MISMATCH", terminalGaps + " terminal payment records are missing their matching lifecycle event."));
        Integer failedEvents = jdbc.queryForObject("SELECT COUNT(*) FROM payment_outbox WHERE status='FAILED'", Integer.class);
        if (failedEvents != null && failedEvents > 0)
            issues.add(new ReconciliationIssue("OUTBOX_PUBLISH_FAILURE", failedEvents + " payment events exhausted the publisher retry limit."));
        long count = jdbc.queryForObject("SELECT COUNT(*) FROM payments", Long.class);
        return new ReconciliationReport(issues.size(), count, wallet.walletsChecked(), issues, Instant.now());
    }

    public PaymentReconciliationView reconciliationDetail(String id, long user) {
        return new PaymentReconciliationView(get(id, user), recovery(id, user), journey(id, user));
    }

    private int collectionSize(Object value) {
        if (value instanceof Collection<?> c) return c.size();
        if (value instanceof Map<?, ?> m) return m.size();
        return 0;
    }

    public List<JourneyView> journey(String id, long user) {
        get(id, user);
        return jdbc.query("SELECT stage,note,occurred_at FROM payment_journey WHERE transaction_id=? ORDER BY event_sequence",
                (r, n) -> new JourneyView(r.getString(1), r.getString(2), r.getTimestamp(3).toInstant()), id);
    }

    public RecoveryView recovery(String id, long user) {
        Row r = byId(id, false);
        if (r.sender() != user && r.receiver() != user)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found");
        return switch (r.status()) {
            case "SUCCESS" -> new RecoveryView(id, "No payment failure", "NONE", "Payment completed successfully.", false);
            case "FAILED" -> new RecoveryView(id, "Payment did not complete", "RELEASE", "Failure was confirmed and no funds remain held.", true);
            case "MANUAL_REVIEW" -> new RecoveryView(id, "Gateway result needs review", "MANUAL_REVIEW", "Funds remain in HOLD. Do not retry this payment.", false);
            default -> new RecoveryView(id, "Waiting for gateway confirmation", r.status(),
                    "Funds remain reserved while PayRescue reconciles the original request. Do not send again.", true);
        };
    }

    public WalletView wallet(long user) {
        clients.provision(user);
        ServiceClients.WalletReply w = clients.balance(user);
        return new WalletView(user, w.balance(), safeHold(w.holdBalance()), w.currency(), w.status());
    }

    public List<LedgerEntryView> ledger(long user) {
        clients.provision(user);
        return clients.ledger(user).stream()
                .map(item -> new LedgerEntryView(item.journalId(), item.commandId(), item.operation(),
                        item.side(), item.amount(), item.createdAt()))
                .toList();
    }

    public WalletView change(long user, BigDecimal amount, boolean deposit, String key) {
        if (key == null || key.isBlank() || key.length() > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid Idempotency-Key header is required");
        BigDecimal safe = amount(amount);
        String operation = deposit ? "DEPOSIT" : "WITHDRAW";
        String desc = deposit ? "Wallet deposit" : "Wallet withdrawal";
        String requestHash = hash(operation + "|" + safe.toPlainString());
        String id = UUID.nameUUIDFromBytes((user + ":" + key).getBytes(StandardCharsets.UTF_8)).toString();

        try {
            tx.executeWithoutResult(s -> {
                Row old = bySenderKey(user, key, false);
                if (old != null) {
                    if (!constantTime(old.requestHash(), requestHash))
                        throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key was already used for a different operation");
                    return;
                }
                Instant now = Instant.now();
                jdbc.update("INSERT INTO payments(transaction_id,sender_id,receiver_id,amount,description,category,operation_type,idempotency_key,request_hash,status,gateway_scenario,gateway_status,gateway_attempts,recovery_deadline,created_at,updated_at,event_sequence,correlation_id) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        id, user, user, safe, desc, "Wallet", operation, key, requestHash, "CREATED",
                        "INTERNAL_WALLET", "NOT_SUBMITTED", 0, now.plusMillis(timeoutMs), now, now, 0, id);
                emitLocked(id, "PAYMENT_CREATED", desc + " requested; wallet command is idempotent.");
            });
        } catch (DuplicateKeyException duplicate) {
            Row old = bySenderKey(user, key, false);
            if (old == null || !constantTime(old.requestHash(), requestHash))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key was already used for a different operation");
        }

        Row payment = byId(id, false);
        if (!terminal(payment.status())) advance(id);
        payment = byId(id, false);
        if ("FAILED".equals(payment.status())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    lastJourneyNote(id, "Wallet operation could not be completed"));
        }
        if (!"SUCCESS".equals(payment.status()))
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Wallet operation is pending; retry with the same Idempotency-Key");
        ServiceClients.WalletReply w = clients.balance(user);
        return new WalletView(user, w.balance(), safeHold(w.holdBalance()), w.currency(), w.status());
    }

    public void sweep() {
        List<String> ids = jdbc.queryForList(
                "SELECT transaction_id FROM payments WHERE status IN ('CREATED','RESERVATION_PENDING','PROCESSING','PENDING','UNKNOWN','MANUAL_REVIEW','SETTLEMENT_PENDING','RELEASE_PENDING') ORDER BY created_at LIMIT 200",
                String.class);
        for (String id : ids) {
            try {
                advance(id);
            } catch (RuntimeException ex) {
                System.err.println("PayRescue could not inspect " + id + ": " + ex.getMessage());
            }
        }
    }

    private void advance(String id) {
        ReentrantLock lock = locks.computeIfAbsent(id, k -> new ReentrantLock());
        lock.lock();
        try {
            advanceLocked(id);
        } finally {
            lock.unlock();
            if (!lock.hasQueuedThreads()) locks.remove(id, lock);
        }
    }

    private void advanceLocked(String id) {
        Row p = byId(id, false);
        if (terminal(p.status())) return;

        if (!"TRANSFER".equals(p.operationType())) {
            try {
                clients.provision(p.sender());
                clients.change(id, p.sender(), p.amount(), "DEPOSIT".equals(p.operationType()));
            } catch (HttpClientErrorException rejected) {
                String reason = extractErrorMessage(rejected, "Wallet operation rejected");
                tryTransition(id, Set.of("CREATED", "RESERVATION_PENDING"), "FAILED", "FAILED",
                        "PAYMENT_FAILED", reason, "FAILED");
                throw new ResponseStatusException(rejected.getStatusCode(), reason);
            } catch (RuntimeException unavailable) {
                tryTransition(id, Set.of("CREATED", "RESERVATION_PENDING"), "RESERVATION_PENDING",
                        "WALLET_UNKNOWN", "PAYMENT_PENDING",
                        "Wallet Service did not confirm the idempotent wallet command; retry will reuse its operation ID.",
                        "WAIT");
                return;
            }
            tryTransition(id, Set.of("CREATED", "RESERVATION_PENDING"), "SUCCESS", "NOT_USED",
                    "FUNDS_SETTLED", "Wallet Service confirmed the demo wallet operation.", "SUCCESS");
            tryTransition(id, Set.of("SUCCESS"), "SUCCESS", "NOT_USED",
                    "PAYMENT_SUCCESS", "Wallet operation completed.", "SUCCESS");
            return;
        }

        if (Set.of("CREATED", "RESERVATION_PENDING").contains(p.status())) {
            try {
                clients.provision(p.sender());
                clients.reserve(id, p.sender(), p.receiver(), p.amount());
            } catch (HttpClientErrorException rejected) {
                String reason = extractErrorMessage(rejected, "Wallet reservation rejected");
                tryTransition(id, Set.of("CREATED", "RESERVATION_PENDING"), "FAILED", "NOT_SUBMITTED",
                        "PAYMENT_FAILED", reason, "FAILED");
                throw new ResponseStatusException(rejected.getStatusCode(), reason);
            } catch (RuntimeException unavailable) {
                tryTransition(id, Set.of("CREATED", "RESERVATION_PENDING"), "RESERVATION_PENDING",
                        "RESERVATION_UNKNOWN", "PAYMENT_PENDING",
                        "Wallet Service did not confirm reservation; retry uses the same operation ID.", "WAIT");
                return;
            }
            tryTransition(id, Set.of("CREATED", "RESERVATION_PENDING"), "PROCESSING", "NOT_SUBMITTED",
                    "FUNDS_RESERVED", "Wallet confirmed reserve. Funds are held pending gateway confirmation.", null);
            p = byId(id, false);
            if (!"PROCESSING".equals(p.status())) return;
            tryTransition(id, Set.of("PROCESSING"), "PROCESSING", "NOT_SUBMITTED",
                    "PAYMENT_PROCESSING", "Payment is being sent to the mock gateway.", null);
        }

        p = byId(id, false);
        if ("SETTLEMENT_PENDING".equals(p.status())) { settle(p); return; }
        if ("RELEASE_PENDING".equals(p.status())) {
            release(p, "FAILED", "Gateway explicitly confirmed failure; retrying the idempotent HOLD release.");
            return;
        }
        if (terminal(p.status())) return;

        if ("PROCESSING".equals(p.status()) && "NOT_SUBMITTED".equals(p.gatewayStatus())) {
            boolean submit = tryMarkSubmitting(id);
            p = byId(id, false);
            if (submit) {
                apply(p, gateway.submit(p));
                return;
            }
        }

        p = byId(id, false);
        if (!Set.of("PROCESSING", "PENDING", "UNKNOWN", "MANUAL_REVIEW").contains(p.status())) return;
        MockPaymentGateway.Reply reply = gateway.enquire(p, Instant.now());
        apply(p, reply);
    }

    private void apply(Row p, MockPaymentGateway.Reply reply) {
        if ("SUCCESS".equals(reply.status())) { settle(p); return; }
        if ("FAILED".equals(reply.status())) { release(p, "FAILED", reply.note()); return; }
        if ("DECLINED_RETRYABLE".equals(reply.status())) {
            if (p.attempts() < 2) {
                tryTransition(p.id(), Set.of("PROCESSING", "PENDING"), "PROCESSING", "NOT_SUBMITTED",
                        "PAYMENT_PROCESSING",
                        "Gateway explicitly declined without settlement; one retry is scheduled with the same transaction ID.",
                        "RETRY");
            } else {
                tryTransition(p.id(), Set.of("PROCESSING", "PENDING"), "MANUAL_REVIEW", "DECLINED_RETRYABLE",
                        "PAYMENT_MANUAL_REVIEW",
                        "Gateway retry limit reached. Reservation remains held because no explicit final FAILED status was received.",
                        "MANUAL_REVIEW");
            }
            return;
        }
        String state = "PENDING".equals(reply.status()) ? "PENDING" : "UNKNOWN";
        Row latest = byId(p.id(), false);
        if ("MANUAL_REVIEW".equals(latest.status()) && latest.deadline().isBefore(Instant.now())) {
            jdbc.update("UPDATE payments SET gateway_status=?,updated_at=? WHERE transaction_id=?",
                    state, Instant.now(), p.id());
            return;
        }
        if (latest.deadline().isBefore(Instant.now())) {
            tryTransition(p.id(), Set.of("PROCESSING", "PENDING", "UNKNOWN", "MANUAL_REVIEW"),
                    "MANUAL_REVIEW", state, "PAYMENT_MANUAL_REVIEW",
                    "Reconciliation deadline expired without explicit SUCCESS or FAILED. Funds remain in HOLD.",
                    "MANUAL_REVIEW");
            return;
        }
        if (latest.status().equals(state)) {
            jdbc.update("UPDATE payments SET gateway_status=?,updated_at=? WHERE transaction_id=?",
                    state, Instant.now(), p.id());
            return;
        }
        String event = "PENDING".equals(state) ? "PAYMENT_PENDING" : "PAYMENT_UNKNOWN";
        tryTransition(p.id(), Set.of("PROCESSING", "PENDING", "UNKNOWN", "MANUAL_REVIEW"), state, state, event,
                reply.note() + " Funds remain in HOLD; no duplicate gateway request will be submitted.", "WAIT");
    }

    private void settle(Row p) {
        try {
            clients.settle(p.id(), p.sender(), p.receiver(), p.amount());
        } catch (RuntimeException unavailable) {
            tryTransition(p.id(), Set.of("PROCESSING", "PENDING", "UNKNOWN", "MANUAL_REVIEW", "SETTLEMENT_PENDING"),
                    "SETTLEMENT_PENDING", "SUCCESS", "PAYMENT_PROCESSING",
                    "Gateway confirmed SUCCESS; Wallet Service settlement is pending and will be retried with the same operation ID.",
                    "WAIT");
            return;
        }
        tryTransition(p.id(), Set.of("PROCESSING", "PENDING", "UNKNOWN", "MANUAL_REVIEW", "SETTLEMENT_PENDING"),
                "SUCCESS", "SUCCESS", "FUNDS_SETTLED", "Wallet confirmed the idempotent settlement.", "SUCCESS");
        tryTransition(p.id(), Set.of("SUCCESS"), "SUCCESS", "SUCCESS", "PAYMENT_SUCCESS",
                "Payment completed after confirmed gateway SUCCESS.", "SUCCESS");
    }

    private void release(Row p, String confirmed, String reason) {
        if (!"FAILED".equals(confirmed)) throw new IllegalStateException("HOLD release requires explicit gateway FAILED");
        try {
            clients.release(p.id(), p.sender(), p.receiver(), p.amount());
        } catch (RuntimeException unavailable) {
            tryTransition(p.id(), Set.of("PROCESSING", "PENDING", "UNKNOWN", "MANUAL_REVIEW", "RELEASE_PENDING"),
                    "RELEASE_PENDING", "FAILED", "PAYMENT_PROCESSING",
                    "Gateway confirmed FAILED; Wallet Service release is pending and will be retried with the same operation ID.",
                    "WAIT");
            return;
        }
        tryTransition(p.id(), Set.of("PROCESSING", "PENDING", "UNKNOWN", "MANUAL_REVIEW", "RELEASE_PENDING"),
                "FAILED", "FAILED", "FUNDS_RELEASED",
                "Wallet Service released HOLD only after explicit FAILED confirmation.", "REVERSE");
        tryTransition(p.id(), Set.of("FAILED"), "FAILED", "FAILED", "PAYMENT_FAILED", reason, "FAILED");
    }

    private boolean tryMarkSubmitting(String id) {
        Boolean won = tx.execute(s -> {
            Row row = byId(id, true);
            if (!"PROCESSING".equals(row.status()) || !"NOT_SUBMITTED".equals(row.gatewayStatus())) return false;
            jdbc.update("UPDATE payments SET gateway_status='SUBMITTING',gateway_attempts=gateway_attempts+1,updated_at=? WHERE transaction_id=?",
                    Instant.now(), id);
            emitLocked(id, "PAYMENT_PROCESSING",
                    "Gateway submission recorded before the external request; recovery will enquire rather than resubmit an uncertain attempt.");
            return true;
        });
        return Boolean.TRUE.equals(won);
    }

    private boolean tryTransition(String id, Set<String> from, String state, String gatewayStatus,
                                  String event, String note, String decision) {
        Boolean changed = tx.execute(s -> {
            Row row = byId(id, true);
            if (!from.contains(row.status())) return false;
            jdbc.update("UPDATE payments SET status=?,gateway_status=?,updated_at=? WHERE transaction_id=?",
                    state, gatewayStatus, Instant.now(), id);
            if (decision != null) {
                jdbc.update("INSERT INTO recovery_decisions(transaction_id,action,reason,decided_by) VALUES (?,?,?,'SYSTEM')",
                        id, decision, note == null ? event : note);
            }
            emitLocked(id, event, note == null ? event : note);
            return true;
        });
        return Boolean.TRUE.equals(changed);
    }

    private void emitLocked(String id, String eventType, String note) {
        Row row = byId(id, true);
        long sequence = row.sequence() + 1;
        Instant now = Instant.now();
        String eventId = UUID.randomUUID().toString();
        jdbc.update("UPDATE payments SET event_sequence=?,updated_at=? WHERE transaction_id=?", sequence, now, id);
        jdbc.update("INSERT INTO payment_journey(transaction_id,event_id,event_sequence,stage,note,occurred_at) VALUES (?,?,?,?,?,?)",
                id, eventId, sequence, eventType, note, now);
        PaymentEvent event = new PaymentEvent(eventId, id, eventType, now, row.sender(), row.receiver(),
                row.amount(), row.status(), row.description(), 1, sequence, row.correlationId());
        try {
            jdbc.update("INSERT INTO payment_outbox(event_id,transaction_id,event_type,payload,next_attempt_at,created_at) VALUES (?,?,?,?,?,?)",
                    eventId, id, eventType, json.writeValueAsString(event), java.sql.Timestamp.from(now), java.sql.Timestamp.from(now));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Payment event serialization failed", e);
        }
    }

    private String lastJourneyNote(String id, String fallback) {
        List<String> notes = jdbc.queryForList(
                "SELECT note FROM payment_journey WHERE transaction_id=? ORDER BY event_sequence DESC LIMIT 1",
                String.class, id);
        return notes.isEmpty() || notes.get(0) == null || notes.get(0).isBlank() ? fallback : notes.get(0);
    }

    private String extractErrorMessage(HttpClientErrorException ex, String fallback) {
        try {
            String body = ex.getResponseBodyAsString();
            if (body != null && !body.isBlank()) {
                var node = json.readTree(body);
                if (node.hasNonNull("message") && !node.get("message").asText().isBlank()) {
                    return node.get("message").asText();
                }
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    private BigDecimal safeHold(BigDecimal holdBalance) {
        return holdBalance == null ? BigDecimal.ZERO : holdBalance;
    }

    private Row byId(String id, boolean lock) {
        List<Row> rows = jdbc.query("SELECT p.*,p.idempotency_key,p.request_hash,p.correlation_id FROM payments p WHERE transaction_id=?" + (lock ? " FOR UPDATE" : ""), ROW, id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found");
        return rows.get(0);
    }

    private Row bySenderKey(long sender, String key, boolean lock) {
        List<Row> rows = jdbc.query("SELECT p.* FROM payments p WHERE sender_id=? AND idempotency_key=?" + (lock ? " FOR UPDATE" : ""), ROW, sender, key);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private PaymentView view(Row r) {
        return new PaymentView(r.id(), r.sender(), r.receiver(), r.amount(), r.status(),
                r.description(), r.category(), r.createdAt(), r.gatewayStatus());
    }

    private BigDecimal amount(BigDecimal value) {
        if (value == null || value.signum() <= 0 || value.scale() > 2)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Amount must be positive and have at most 2 decimal places");
        return value;
    }

    private String classify(String s) {
        String x = s.toLowerCase(Locale.ROOT);
        if (x.matches(".*(dinner|lunch|restaurant|food|cafe|grocery|groceries).*")) return "Food & Dining";
        if (x.matches(".*(movie|concert|game|music|netflix).*")) return "Entertainment";
        if (x.matches(".*(flight|hotel|travel|cab|uber|train).*")) return "Travel";
        if (x.matches(".*(electricity|water bill|internet|recharge|utility).*")) return "Utilities";
        if (x.matches(".*(shop|clothes|fashion|amazon|purchase).*")) return "Shopping";
        return "Transfers";
    }

    private String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private boolean constantTime(String a, String b) {
        return a != null && b != null && MessageDigest.isEqual(a.getBytes(StandardCharsets.US_ASCII), b.getBytes(StandardCharsets.US_ASCII));
    }

    private boolean terminal(String s) {
        return Set.of("SUCCESS", "FAILED").contains(s);
    }

    public DashboardView dashboard(long user) {
        WalletView w = wallet(user);
        List<PaymentView> list = list(user);
        long success = list.stream().filter(p -> "SUCCESS".equals(p.status())).count();
        long failed = list.stream().filter(p -> "FAILED".equals(p.status())).count();
        long pending = list.stream().filter(p -> ACTIVE_STATUSES.contains(p.status())).count();
        ZoneId zone = ZoneId.systemDefault();
        YearMonth currentMonth = YearMonth.now(zone);
        BigDecimal spent = list.stream()
                .filter(p -> p.senderId() == user && "SUCCESS".equals(p.status())
                        && p.category() != null && !p.category().equals("Wallet")
                        && YearMonth.from(p.createdAt().atZone(zone)).equals(currentMonth))
                .map(PaymentView::amount).reduce(BigDecimal.ZERO, BigDecimal::add);

        List<TrendPoint> trend = new ArrayList<>();
        for (int i = 5; i >= 0; i--) {
            YearMonth ym = currentMonth.minusMonths(i);
            BigDecimal monthTotal = list.stream()
                    .filter(p -> p.senderId() == user && "SUCCESS".equals(p.status())
                            && p.category() != null && !p.category().equals("Wallet")
                            && YearMonth.from(p.createdAt().atZone(zone)).equals(ym))
                    .map(PaymentView::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
            trend.add(new TrendPoint(ym.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH), monthTotal));
        }

        return new DashboardView(w, list.size(), success, failed, pending, list.stream().limit(8).toList(), spent, trend);
    }

    public record Row(String id, long sender, long receiver, BigDecimal amount, String description, String category,
                      String operationType, String status, String scenario, String gatewayStatus, int attempts,
                      Instant createdAt, Instant deadline, long sequence, String correlationId, String requestHash) {}
    public record ReconciliationIssue(String code, String detail) {}
    public record ReconciliationReport(int issueCount, long paymentsChecked, int walletsChecked,
                                       List<ReconciliationIssue> issues, Instant checkedAt) {}
}
