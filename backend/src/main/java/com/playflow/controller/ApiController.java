package com.playflow.controller;

import com.playflow.dto.ApiDtos.*;
import com.playflow.security.AuthenticatedUser;
import com.playflow.service.AuthService;
import com.playflow.service.UserDirectoryClient;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/** Compatibility HTTP facade. Wallet and payment data are owned by their respective services. */
@RestController
@RequestMapping("/api")
public class ApiController {
    private final AuthService auth;
    private final UserDirectoryClient users;

    public ApiController(AuthService auth, UserDirectoryClient users) {
        this.auth = auth;
        this.users = users;
    }

    @PostMapping("/auth/register")
    public AuthResponse register(@Valid @RequestBody RegisterRequest body) { return auth.register(body); }

    @PostMapping("/auth/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest body) { return auth.login(body); }

    @GetMapping("/users/me")
    public UserView me(@AuthenticationPrincipal AuthenticatedUser user) { return users.byEmail(user.email()); }

    @PutMapping("/users/me")
    public UserView update(@AuthenticationPrincipal AuthenticatedUser user, @RequestBody ProfileRequest body) {
        return users.updateProfile(user.email(), body);
    }

    @GetMapping("/users/lookup")
    public RecipientView lookup(@AuthenticationPrincipal AuthenticatedUser user,
                                @RequestParam(required = false) String query,
                                @RequestParam(name = "emailToFind", required = false) String legacyQuery,
                                @RequestParam(required = false) String contactName) {
        String value = query != null ? query : legacyQuery;
        if (value == null || value.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a phone number");
        return users.lookup(user.email(), value, contactName);
    }

    @GetMapping("/admin/users")
    public List<UserView> adminUsers() { return users.adminUsers(); }

    @PutMapping("/admin/users/{userId}/role")
    public UserView updateUserRole(@AuthenticationPrincipal AuthenticatedUser user,
                                   @PathVariable Long userId, @RequestParam String role) {
        return users.updateRole(user.email(), userId, role);
    }
}
