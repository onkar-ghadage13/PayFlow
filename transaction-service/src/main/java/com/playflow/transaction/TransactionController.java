package com.playflow.transaction;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/transactions")
public class TransactionController {
    private final JdbcTemplate jdbc;
    private final JwtIdentity identity;

    public TransactionController(JdbcTemplate jdbc, JwtIdentity identity) {
        this.jdbc = jdbc;
        this.identity = identity;
    }

    @GetMapping
    public List<Map<String, Object>> list(@RequestHeader(value = "Authorization", required = false) String auth,
                                          @RequestParam(required = false) String status,
                                          @RequestParam(required = false) String type,
                                          @RequestParam(required = false) Integer page,
                                          @RequestParam(required = false) Integer size) {
        long id = identity.userId(auth);
        StringBuilder sql = new StringBuilder(
                "SELECT transaction_id AS transactionId,sender_id AS senderId,receiver_id AS receiverId,amount,status,description,occurred_at AS createdAt "
                        + "FROM transaction_records WHERE ");
        List<Object> args = new ArrayList<>();
        String normalizedType = type == null ? "" : type.trim().toLowerCase(Locale.ROOT);
        if ("sent".equals(normalizedType)) {
            sql.append("sender_id=?");
            args.add(id);
        } else if ("received".equals(normalizedType)) {
            sql.append("receiver_id=? AND sender_id<>?");
            args.add(id);
            args.add(id);
        } else {
            sql.append("(sender_id=? OR receiver_id=?)");
            args.add(id);
            args.add(id);
        }
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            sql.append(" AND status=?");
            args.add(status.trim().toUpperCase(Locale.ROOT));
        }
        int limit = size == null ? 200 : Math.min(200, Math.max(1, size));
        int offset = page == null ? 0 : Math.max(0, page) * limit;
        sql.append(" ORDER BY occurred_at DESC LIMIT ? OFFSET ?");
        args.add(limit);
        args.add(offset);
        return jdbc.queryForList(sql.toString(), args.toArray()).stream().map(this::withCategory).toList();
    }

    @GetMapping("/dashboard")
    public Map<String, Object> dashboard(@RequestHeader(value = "Authorization", required = false) String auth) {
        long id = identity.userId(auth);
        List<Map<String, Object>> recent = list(auth, null, null, 0, 8);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM transaction_records WHERE sender_id=? OR receiver_id=?", Long.class, id, id);
        Long success = jdbc.queryForObject("SELECT COUNT(*) FROM transaction_records WHERE (sender_id=? OR receiver_id=?) AND status='SUCCESS'", Long.class, id, id);
        Long failed = jdbc.queryForObject("SELECT COUNT(*) FROM transaction_records WHERE (sender_id=? OR receiver_id=?) AND status='FAILED'", Long.class, id, id);
        Long pending = jdbc.queryForObject("SELECT COUNT(*) FROM transaction_records WHERE (sender_id=? OR receiver_id=?) AND status NOT IN ('SUCCESS','FAILED')", Long.class, id, id);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalCount", total == null ? 0L : total);
        result.put("successCount", success == null ? 0L : success);
        result.put("failedCount", failed == null ? 0L : failed);
        result.put("pendingCount", pending == null ? 0L : pending);
        result.put("recentTransactions", recent);
        return result;
    }

    @GetMapping("/reconciliation")
    public Map<String, Object> reconciliation(@RequestHeader(value = "Authorization", required = false) String auth) {
        long id = identity.userId(auth);
        List<Map<String, Object>> pendingItems = jdbc.queryForList(
                "SELECT transaction_id AS transactionId,sender_id AS senderId,receiver_id AS receiverId,amount,status,description,occurred_at AS createdAt,last_event_sequence AS eventSequence "
                        + "FROM transaction_records WHERE (sender_id=? OR receiver_id=?) AND status NOT IN ('SUCCESS','FAILED') ORDER BY occurred_at DESC LIMIT 100",
                id, id).stream().map(this::withCategory).toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("unresolvedCount", pendingItems.size());
        result.put("transactions", pendingItems);
        return result;
    }

    @GetMapping("/{transactionId}")
    public Map<String, Object> detail(@RequestHeader(value = "Authorization", required = false) String auth,
                                      @PathVariable String transactionId) {
        long id = identity.userId(auth);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT transaction_id AS transactionId,sender_id AS senderId,receiver_id AS receiverId,amount,status,description,occurred_at AS createdAt,correlation_id AS correlationId,last_event_sequence AS eventSequence "
                        + "FROM transaction_records WHERE transaction_id=? AND (sender_id=? OR receiver_id=?)",
                transactionId, id, id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Transaction not found");
        return withCategory(rows.get(0));
    }

    @GetMapping({"/{transactionId}/journey", "/{transactionId}/timeline"})
    public List<Map<String, Object>> journey(@RequestHeader(value = "Authorization", required = false) String auth,
                                             @PathVariable String transactionId) {
        long id = identity.userId(auth);
        Integer ok = jdbc.queryForObject(
                "SELECT COUNT(*) FROM transaction_records WHERE transaction_id=? AND (sender_id=? OR receiver_id=?)",
                Integer.class, transactionId, id, id);
        if (ok == null || ok == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Transaction not found");
        return jdbc.queryForList(
                "SELECT event_id AS eventId,event_sequence AS eventSequence,stage,note,occurred_at AS occurredAt "
                        + "FROM transaction_journey WHERE transaction_id=? ORDER BY event_sequence,occurred_at,id",
                transactionId);
    }

    private Map<String, Object> withCategory(Map<String, Object> row) {
        Map<String, Object> result = new LinkedHashMap<>(row);
        String text = String.valueOf(row.getOrDefault("description", "")).toLowerCase(Locale.ROOT);
        String category = text.matches(".*(dinner|lunch|restaurant|food|cafe|grocery|groceries).*") ? "Food & Dining"
                : text.matches(".*(movie|concert|game|music|netflix).*") ? "Entertainment"
                : text.matches(".*(flight|hotel|travel|cab|uber|train).*") ? "Travel"
                : text.matches(".*(electricity|water bill|internet|recharge|utility).*") ? "Utilities"
                : text.matches(".*(shop|clothes|fashion|amazon|purchase).*") ? "Shopping"
                : "Transfers";
        result.put("category", category);
        return result;
    }
}
