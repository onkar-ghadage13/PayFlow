package com.playflow.insights;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/users/me/spending-limits")
public class SpendingLimitsController {
    private final JdbcTemplate jdbc;
    private final JwtService jwt;

    public SpendingLimitsController(JdbcTemplate jdbc, JwtService jwt) {
        this.jdbc = jdbc;
        this.jwt = jwt;
    }

    @GetMapping
    public Map<String, Object> get(@RequestHeader(value = "Authorization", required = false) String authorization) {
        Long userId = userId(authorization);
        jdbc.update("INSERT IGNORE INTO insight_spending_limits (user_id) VALUES (?)", userId);
        return jdbc.queryForMap("SELECT user_id AS userId,daily_limit AS dailyLimit,monthly_limit AS monthlyLimit,updated_at AS updatedAt FROM insight_spending_limits WHERE user_id=?", userId);
    }

    @PutMapping
    public Map<String, Object> update(@RequestHeader(value = "Authorization", required = false) String authorization,
                                      @RequestBody SpendingLimitRequest body) {
        Long userId = userId(authorization);
        if (body.dailyLimit() == null || body.monthlyLimit() == null || body.dailyLimit().signum() <= 0
                || body.monthlyLimit().compareTo(body.dailyLimit()) < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Limits must be positive and monthly limit must be at least daily limit");
        }
        jdbc.update("INSERT INTO insight_spending_limits (user_id,daily_limit,monthly_limit,updated_at) VALUES (?,?,?,?) "
                        + "ON DUPLICATE KEY UPDATE daily_limit=VALUES(daily_limit),monthly_limit=VALUES(monthly_limit),updated_at=VALUES(updated_at)",
                userId, body.dailyLimit(), body.monthlyLimit(), Timestamp.from(Instant.now()));
        return get(authorization);
    }

    private Long userId(String authorization) {
        try {
            if (authorization == null || !authorization.startsWith("Bearer ")) throw new IllegalArgumentException();
            return jwt.userId(authorization.substring(7));
        } catch (RuntimeException invalidToken) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Valid sign-in required");
        }
    }

    public record SpendingLimitRequest(BigDecimal dailyLimit, BigDecimal monthlyLimit) {}
}
