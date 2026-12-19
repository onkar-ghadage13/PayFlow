package com.playflow.notification;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {
    private final NotificationRepository notifications;
    private final JwtService jwt;

    public NotificationController(NotificationRepository notifications, JwtService jwt) {
        this.notifications = notifications;
        this.jwt = jwt;
    }

    @GetMapping
    public List<NotificationView> list(@RequestHeader(value = "Authorization", required = false) String authorization) {
        Long userId = authenticatedUser(authorization);
        return notifications.findByUserIdOrderByCreatedAtDesc(userId).stream().map(this::view).toList();
    }

    @PutMapping("/{notificationId}/read")
    public NotificationView markRead(@RequestHeader(value = "Authorization", required = false) String authorization,
                                     @PathVariable Long notificationId) {
        Long userId = authenticatedUser(authorization);
        NotificationRecord notification = notifications.findByIdAndUserId(notificationId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification not found"));
        notification.read = true;
        return view(notifications.save(notification));
    }

    @PutMapping("/read-all")
    public Map<String, Integer> markAllRead(@RequestHeader(value = "Authorization", required = false) String authorization) {
        Long userId = authenticatedUser(authorization);
        List<NotificationRecord> unread = notifications.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .filter(notification -> !notification.read).toList();
        unread.forEach(notification -> notification.read = true);
        notifications.saveAll(unread);
        return Map.of("updated", unread.size());
    }

    private Long authenticatedUser(String authorization) {
        try {
            if (authorization == null || !authorization.startsWith("Bearer ")) throw new IllegalArgumentException();
            return jwt.userId(authorization.substring(7));
        } catch (RuntimeException invalidToken) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Valid sign-in required");
        }
    }

    private NotificationView view(NotificationRecord notification) {
        return new NotificationView(notification.id, notification.message, notification.transactionId,
                notification.createdAt, notification.read);
    }

    public record NotificationView(Long id, String message, String transactionId, Instant createdAt, boolean read) {}
}
