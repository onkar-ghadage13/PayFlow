package com.playflow.service;

import com.playflow.dto.ApiDtos.AuthResponse;
import com.playflow.dto.ApiDtos.LoginRequest;
import com.playflow.dto.ApiDtos.ProfileRequest;
import com.playflow.dto.ApiDtos.RecipientView;
import com.playflow.dto.ApiDtos.RegisterRequest;
import com.playflow.dto.ApiDtos.UserView;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** HTTP boundary to User Service; the payment backend never queries the User Service schema. */
@Component
public class UserDirectoryClient {
    private final RestClient http;
    private final String internalToken;

    public UserDirectoryClient(RestClient.Builder builder,
                               @Value("${app.user-service.url:http://localhost:8083}") String baseUrl,
                               @Value("${app.internal-token:local-internal-token-change-before-deployment}") String internalToken) {
        this.http = builder.baseUrl(baseUrl).build();
        this.internalToken = internalToken;
    }

    public AuthResponse register(RegisterRequest request) {
        return http.post().uri("/api/auth/register").body(request).retrieve().body(AuthResponse.class);
    }

    public AuthResponse login(LoginRequest request) {
        return http.post().uri("/api/auth/login").body(request).retrieve().body(AuthResponse.class);
    }

    public UserView byEmail(String email) {
        return http.get().uri(builder -> builder.path("/api/internal/users/by-email").queryParam("email", email).build())
                .header("X-Internal-Token", internalToken).retrieve().body(UserView.class);
    }

    public UserView updateProfile(String email, ProfileRequest request) {
        return http.put().uri(builder -> builder.path("/api/internal/users/by-email").queryParam("email", email).build())
                .header("X-Internal-Token", internalToken).body(request).retrieve().body(UserView.class);
    }

    public RecipientView lookup(String email, String phone, String contactName) {
        return http.post().uri("/api/internal/users/lookup").header("X-Internal-Token", internalToken)
                .body(new LookupRequest(email, phone, contactName)).retrieve().body(RecipientView.class);
    }

    public boolean existsById(Long id) {
        return Boolean.TRUE.equals(http.get().uri("/api/internal/users/exists/{id}", id)
                .header("X-Internal-Token", internalToken).retrieve().body(Boolean.class));
    }

    public List<Long> ids() {
        return http.get().uri("/api/internal/users/ids").header("X-Internal-Token", internalToken)
                .retrieve().body(new org.springframework.core.ParameterizedTypeReference<>() {});
    }

    public List<UserView> adminUsers() {
        return http.get().uri("/api/internal/admin/users").header("X-Internal-Token", internalToken)
                .retrieve().body(new org.springframework.core.ParameterizedTypeReference<>() {});
    }

    public UserView updateRole(String actorEmail, Long userId, String role) {
        return http.put().uri(builder -> builder.path("/api/internal/admin/users/{id}/role")
                        .queryParam("actorEmail", actorEmail).queryParam("role", role).build(userId))
                .header("X-Internal-Token", internalToken).retrieve().body(UserView.class);
    }

    public record LookupRequest(String email, String phone, String contactName) {}
}
