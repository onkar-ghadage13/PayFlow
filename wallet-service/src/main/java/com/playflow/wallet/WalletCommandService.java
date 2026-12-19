package com.playflow.wallet;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class WalletCommandService {
    private final JdbcTemplate jdbc;

    public WalletCommandService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional
    public WalletView provision(Long userId) {
        jdbc.update("INSERT IGNORE INTO wallet_accounts(owner_user_id,account_type,balance,currency,status) VALUES (?,'AVAILABLE',0.00,'INR','ACTIVE')", userId);
        return balance(userId);
    }

    @Transactional(readOnly = true)
    public WalletView balance(Long userId) {
        return java.util.Optional.ofNullable(jdbc.query("SELECT id,owner_user_id,balance,currency,status FROM wallet_accounts WHERE owner_user_id=?",
                rs -> rs.next() ? new WalletView(rs.getLong("owner_user_id"), rs.getBigDecimal("balance"),
                        activeHoldAmount(rs.getLong("id")), rs.getString("currency"), rs.getString("status")) : null,
                userId)).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Wallet not found"));
    }

    @Transactional(readOnly = true)
    public List<LedgerEntryView> ledger(Long userId) {
        Long accountId = accountIdForUser(userId);
        return jdbc.query(
                "SELECT j.journal_id,j.command_id,j.operation,e.side,e.amount,e.created_at FROM ledger_entries e "
                        + "JOIN ledger_journals j ON j.journal_id=e.journal_id WHERE e.account_id=? ORDER BY e.id DESC LIMIT 100",
                (rs, row) -> new LedgerEntryView(rs.getString("journal_id"), rs.getString("command_id"),
                        rs.getString("operation"), rs.getString("side"), rs.getBigDecimal("amount"),
                        rs.getTimestamp("created_at").toInstant()),
                accountId);
    }

    @Transactional
    public WalletView reserve(TransferCommand command) {
        validateAmount(command.amount());
        Long sender = accountIdForUser(command.senderId());
        Long receiver = ensureAccount(command.receiverId());
        Long hold = accountIdForSystem("HOLD");
        Map<Long,BigDecimal> locked = lockAccounts(List.of(sender, receiver, hold));
        if (existing("RESERVE", command.transactionId(), command.amount(), sender, hold, receiver))
            return view(command.senderId(), locked.get(sender), activeHoldAmount(sender));
        requireEnough(locked.get(sender), command.amount());
        record("RESERVE", command.transactionId(), command.amount(), sender, hold, receiver);
        change(sender, command.amount().negate());
        change(hold, command.amount());
        return view(command.senderId(), locked.get(sender).subtract(command.amount()), activeHoldAmount(sender));
    }

    @Transactional
    public WalletView settle(ResolutionCommand command) {
        validateAmount(command.amount());
        if (!"SUCCESS".equals(command.confirmedStatus())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Settlement requires explicit SUCCESS confirmation");
        Reservation reservation = requireReservation(command.transactionId(), command.amount());
        Long hold = accountIdForSystem("HOLD");
        Map<Long,BigDecimal> locked = lockAccounts(List.of(hold, reservation.receiverAccountId()));
        ensureNoConflictingResolution(command.transactionId(), "SETTLE");
        if (existing("SETTLE", command.transactionId(), command.amount(), hold, reservation.receiverAccountId(), null))
            return view(command.receiverId(), locked.get(reservation.receiverAccountId()), activeHoldAmount(reservation.receiverAccountId()));
        requireEnough(locked.get(hold), command.amount());
        record("SETTLE", command.transactionId(), command.amount(), hold, reservation.receiverAccountId(), null);
        change(hold, command.amount().negate());
        change(reservation.receiverAccountId(), command.amount());
        return view(command.receiverId(), locked.get(reservation.receiverAccountId()).add(command.amount()), activeHoldAmount(reservation.receiverAccountId()));
    }

    @Transactional
    public WalletView release(ResolutionCommand command) {
        validateAmount(command.amount());
        if (!"FAILED".equals(command.confirmedStatus())) throw new ResponseStatusException(HttpStatus.CONFLICT, "HOLD funds can be released only after explicit FAILED confirmation");
        Reservation reservation = requireReservation(command.transactionId(), command.amount());
        Long hold = accountIdForSystem("HOLD");
        Map<Long,BigDecimal> locked = lockAccounts(List.of(hold, reservation.senderAccountId()));
        ensureNoConflictingResolution(command.transactionId(), "RELEASE");
        if (existing("RELEASE", command.transactionId(), command.amount(), hold, reservation.senderAccountId(), null))
            return view(command.senderId(), locked.get(reservation.senderAccountId()), activeHoldAmount(reservation.senderAccountId()));
        requireEnough(locked.get(hold), command.amount());
        record("RELEASE", command.transactionId(), command.amount(), hold, reservation.senderAccountId(), null);
        change(hold, command.amount().negate());
        change(reservation.senderAccountId(), command.amount());
        return view(command.senderId(), locked.get(reservation.senderAccountId()).add(command.amount()), activeHoldAmount(reservation.senderAccountId()));
    }

    @Transactional
    public WalletView change(ChangeCommand command) {
        validateAmount(command.amount());
        if (command.commandId() == null || command.commandId().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Wallet command ID is required");
        Long user = accountIdForUser(command.userId());
        Long source = accountIdForSystem("DEMO_SOURCE");
        Map<Long,BigDecimal> locked = lockAccounts(List.of(user, source));
        String operation = command.deposit() ? "DEPOSIT" : "WITHDRAW";
        if (existing(operation, command.commandId(), command.amount(), command.deposit() ? source : user,
                command.deposit() ? user : source, null)) return view(command.userId(), locked.get(user), activeHoldAmount(user));
        if (!command.deposit()) requireEnough(locked.get(user), command.amount());
        Long debit = command.deposit() ? source : user;
        Long credit = command.deposit() ? user : source;
        record(operation, command.commandId(), command.amount(), debit, credit, null);
        change(debit, command.amount().negate());
        change(credit, command.amount());
        return view(command.userId(), locked.get(user).add(command.deposit() ? command.amount() : command.amount().negate()), activeHoldAmount(user));
    }

    @Transactional(readOnly = true)
    public ReconciliationReport reconcile() {
        List<JournalBalance> unbalanced = jdbc.query("SELECT j.journal_id, COALESCE(SUM(CASE WHEN e.side='DEBIT' THEN e.amount ELSE 0 END),0) debits, COALESCE(SUM(CASE WHEN e.side='CREDIT' THEN e.amount ELSE 0 END),0) credits FROM ledger_journals j LEFT JOIN ledger_entries e ON e.journal_id=j.journal_id GROUP BY j.journal_id HAVING debits<>credits",
                (rs, row) -> new JournalBalance(rs.getString("journal_id"), rs.getBigDecimal("debits"), rs.getBigDecimal("credits")));
        List<AccountBalance> mismatches = jdbc.query("SELECT a.id,a.owner_user_id,a.system_code,a.balance,COALESCE(SUM(CASE WHEN e.side='CREDIT' THEN e.amount ELSE -e.amount END),0) ledger_balance FROM wallet_accounts a LEFT JOIN ledger_entries e ON e.account_id=a.id GROUP BY a.id HAVING a.balance<>ledger_balance",
                (rs, row) -> new AccountBalance(rs.getLong("id"), (Long) rs.getObject("owner_user_id"), rs.getString("system_code"), rs.getBigDecimal("balance"), rs.getBigDecimal("ledger_balance")));
        Integer accounts = jdbc.queryForObject("SELECT COUNT(*) FROM wallet_accounts WHERE owner_user_id IS NOT NULL", Integer.class);
        return new ReconciliationReport(unbalanced, mismatches, accounts == null ? 0 : accounts);
    }

    private BigDecimal activeHoldAmount(Long senderAccountId) {
        BigDecimal hold = jdbc.queryForObject(
                "SELECT COALESCE(SUM(r.amount), 0.00) FROM ledger_journals r WHERE r.operation='RESERVE' AND r.source_account_id=? "
                        + "AND NOT EXISTS (SELECT 1 FROM ledger_journals f WHERE f.command_id=r.command_id AND f.operation IN ('SETTLE','RELEASE'))",
                BigDecimal.class, senderAccountId);
        return hold == null ? BigDecimal.ZERO.setScale(2) : hold;
    }

    private Reservation requireReservation(String transactionId, BigDecimal amount) {
        List<Reservation> rows = jdbc.query("SELECT j.amount,j.source_account_id,j.receiver_account_id FROM ledger_journals j WHERE j.operation='RESERVE' AND j.command_id=?",
                (rs, row) -> new Reservation(rs.getBigDecimal("amount"), rs.getLong("source_account_id"), rs.getLong("receiver_account_id")), transactionId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment has no wallet reservation");
        Reservation value = rows.get(0);
        if (value.amount().compareTo(amount) != 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Wallet command amount does not match the reservation");
        return value;
    }

    private Long accountIdForUser(Long userId) {
        return java.util.Optional.ofNullable(jdbc.query("SELECT id FROM wallet_accounts WHERE owner_user_id=?", rs -> rs.next() ? rs.getLong(1) : null, userId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Wallet not found"));
    }

    private Long ensureAccount(Long userId) {
        jdbc.update("INSERT IGNORE INTO wallet_accounts(owner_user_id,account_type,balance,currency,status) VALUES (?,'AVAILABLE',0.00,'INR','ACTIVE')", userId);
        return accountIdForUser(userId);
    }

    private Long accountIdForSystem(String code) {
        return java.util.Optional.ofNullable(jdbc.query("SELECT id FROM wallet_accounts WHERE system_code=?", rs -> rs.next() ? rs.getLong(1) : null, code))
                .orElseThrow(() -> new IllegalStateException("Missing system wallet account " + code));
    }

    private Map<Long,BigDecimal> lockAccounts(List<Long> ids) {
        List<Long> ordered = ids.stream().distinct().sorted().toList();
        String placeholders = String.join(",", java.util.Collections.nCopies(ordered.size(), "?"));
        List<Account> rows = jdbc.query("SELECT id,balance FROM wallet_accounts WHERE id IN (" + placeholders + ") ORDER BY id FOR UPDATE",
                (rs, row) -> new Account(rs.getLong("id"), rs.getBigDecimal("balance")), ordered.toArray());
        if (rows.size() != ordered.size()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Wallet account not found");
        Map<Long,BigDecimal> balances = new HashMap<>();
        rows.forEach(row -> balances.put(row.id(), row.balance()));
        return balances;
    }

    private boolean existing(String operation, String commandId, BigDecimal amount, Long debit, Long credit, Long receiver) {
        List<ExistingCommand> found = jdbc.query("SELECT amount,source_account_id,target_account_id,receiver_account_id FROM ledger_journals WHERE operation=? AND command_id=?",
                (rs, row) -> new ExistingCommand(rs.getBigDecimal("amount"), (Long) rs.getObject("source_account_id"), (Long) rs.getObject("target_account_id"), (Long) rs.getObject("receiver_account_id")), operation, commandId);
        if (found.isEmpty()) return false;
        ExistingCommand prior = found.get(0);
        if (prior.amount().compareTo(amount) != 0 || !java.util.Objects.equals(prior.debitAccount(), debit)
                || !java.util.Objects.equals(prior.creditAccount(), credit) || !java.util.Objects.equals(prior.receiverAccount(), receiver))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Wallet command ID was reused with different details");
        return true;
    }

    private void ensureNoConflictingResolution(String transactionId, String requestedOperation) {
        String conflicting = "SETTLE".equals(requestedOperation) ? "RELEASE" : "SETTLE";
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM ledger_journals WHERE operation=? AND command_id=?", Integer.class,
                conflicting, transactionId);
        if (count != null && count > 0)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment already has the opposite terminal wallet operation");
    }

    private void record(String operation, String commandId, BigDecimal amount, Long debit, Long credit, Long receiver) {
        new BalancedJournal(amount, amount);
        String journalId = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO ledger_journals(journal_id,command_id,operation,amount,source_account_id,target_account_id,receiver_account_id) VALUES (?,?,?,?,?,?,?)",
                journalId, commandId, operation, amount, debit, credit, receiver);
        jdbc.update("INSERT INTO ledger_entries(journal_id,account_id,side,amount) VALUES (?,?, 'DEBIT', ?),(?,?, 'CREDIT', ?)",
                journalId, debit, amount, journalId, credit, amount);
    }

    private void change(Long accountId, BigDecimal delta) {
        jdbc.update("UPDATE wallet_accounts SET balance=balance+? WHERE id=?", delta, accountId);
    }
    private void requireEnough(BigDecimal available, BigDecimal amount) {
        if (available.compareTo(amount) < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Insufficient available wallet balance");
    }
    private void validateAmount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0 || amount.scale() > 2)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Amount must be positive and have at most 2 decimal places");
    }
    private WalletView view(Long userId, BigDecimal balance, BigDecimal holdBalance) { return new WalletView(userId, balance, holdBalance, "INR", "ACTIVE"); }

    public record WalletView(Long userId, BigDecimal balance, BigDecimal holdBalance, String currency, String status) {}
    public record LedgerEntryView(String journalId, String commandId, String operation, String side, BigDecimal amount, java.time.Instant createdAt) {}
    public record TransferCommand(String transactionId, Long senderId, Long receiverId, BigDecimal amount) {}
    public record ResolutionCommand(String transactionId, Long senderId, Long receiverId, BigDecimal amount, String confirmedStatus) {}
    public record ChangeCommand(String commandId, Long userId, BigDecimal amount, boolean deposit) {}
    public record ReconciliationReport(List<JournalBalance> unbalancedJournals, List<AccountBalance> accountMismatches, int walletsChecked) {}
    public record JournalBalance(String journalId, BigDecimal debits, BigDecimal credits) {}
    public record AccountBalance(Long accountId, Long userId, String systemCode, BigDecimal balance, BigDecimal ledgerBalance) {}
    private record Account(Long id, BigDecimal balance) {}
    private record ExistingCommand(BigDecimal amount, Long debitAccount, Long creditAccount, Long receiverAccount) {}
    private record Reservation(BigDecimal amount, Long senderAccountId, Long receiverAccountId) {}
}
