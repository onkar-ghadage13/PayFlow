package com.playflow.insights;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/insights/transactions")
public class TransactionReadController {
    private final JdbcTemplate jdbc;
    private final JwtService jwt;

    public TransactionReadController(JdbcTemplate jdbc, JwtService jwt) {
        this.jdbc = jdbc;
        this.jwt = jwt;
    }

    @GetMapping
    public List<Map<String, Object>> list(@RequestHeader(value = "Authorization", required = false) String authorization) {
        Long userId = userId(authorization);
        return jdbc.queryForList("SELECT transaction_id AS transactionId,sender_id AS senderId,receiver_id AS receiverId,amount,status,description,category,occurred_at AS createdAt "
                + "FROM insight_transactions WHERE sender_id=? OR receiver_id=? ORDER BY occurred_at DESC LIMIT 200", userId, userId);
    }

    private Long userId(String authorization) {
        try {
            if (authorization == null || !authorization.startsWith("Bearer ")) throw new IllegalArgumentException();
            return jwt.userId(authorization.substring(7));
        } catch (RuntimeException invalidToken) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Valid sign-in required");
        }
    }
}
