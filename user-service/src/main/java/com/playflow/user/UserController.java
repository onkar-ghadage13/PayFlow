package com.playflow.user;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class UserController {
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final UserJwtService jwt;
    private final String internalToken;

    public UserController(UserRepository users, PasswordEncoder passwords, UserJwtService jwt,
                          @Value("${app.internal-token}") String internalToken) {
        this.users = users;
        this.passwords = passwords;
        this.jwt = jwt;
        this.internalToken = internalToken;
    }

    @PostMapping("/auth/register")
    public AuthResponse register(@Valid @RequestBody RegisterRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        String phone = normalizePhone(request.phoneNumber());
        if (users.existsByEmailIgnoreCase(email)) throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists");
        if (users.existsByPhoneNumber(phone)) throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this phone number already exists");
        UserAccount user = users.saveAndFlush(new UserAccount(request.name().trim(), email, phone, passwords.encode(request.password())));
        return response(user);
    }

    @PostMapping("/auth/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        UserAccount user = users.findByEmailIgnoreCase(request.email().trim())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password"));
        if (!passwords.matches(request.password(), user.passwordHash))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        return response(user);
    }

    @GetMapping("/users/me")
    public UserView me(@AuthenticationPrincipal String email) { return view(current(email)); }

    @PutMapping("/users/me")
    public UserView updateProfile(@AuthenticationPrincipal String email, @RequestBody ProfileRequest request) {
        if (request.name() == null || request.name().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name is required");
        UserAccount user = current(email);
        user.name = request.name().trim();
        return view(users.save(user));
    }

    @GetMapping("/users/lookup")
    public RecipientView lookup(@AuthenticationPrincipal String email,
                                @RequestParam(required = false) String query,
                                @RequestParam(name = "emailToFind", required = false) String legacyQuery,
                                @RequestParam(required = false) String contactName) {
        UserAccount self = current(email);
        String value = query != null ? query : legacyQuery;
        if (value == null || value.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a phone number");
        String phone = normalizePhone(value);
        if (phone.length() != 10) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a 10-digit phone number");
        UserAccount recipient = users.findByPhoneNumber(phone).orElseGet(() -> createDemoRecipient(phone, contactName));
        if (self.id.equals(recipient.id)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You cannot transfer money to yourself");
        return new RecipientView(recipient.id, recipient.name, "••••••" + recipient.phoneNumber.substring(Math.max(0, recipient.phoneNumber.length() - 4)));
    }

    @GetMapping("/admin/users")
    public List<UserView> adminUsers() { return users.findAllByOrderByIdAsc().stream().map(this::view).toList(); }

    @PutMapping("/admin/users/{userId}/role")
    public UserView updateRole(@AuthenticationPrincipal String actorEmail, @PathVariable Long userId, @RequestParam String role) {
        String next = role.toUpperCase(Locale.ROOT);
        if (!Set.of("USER", "ADMIN").contains(next)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Role must be USER or ADMIN");
        UserAccount user = users.findById(userId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        if ("ADMIN".equals(user.role) && "USER".equals(next)
                && (user.email.equalsIgnoreCase(actorEmail) || users.countByRole("ADMIN") <= 1))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Keep at least one other administrator active");
        user.role = next;
        return view(users.save(user));
    }

    @GetMapping("/internal/users/by-email")
    public UserView byEmail(@RequestParam String email, @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        requireInternal(token);
        return view(users.findByEmailIgnoreCase(email).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found")));
    }

    @PutMapping("/internal/users/by-email")
    public UserView updateByEmail(@RequestParam String email, @RequestHeader(value = "X-Internal-Token", required = false) String token,
                                  @RequestBody ProfileRequest request) {
        requireInternal(token);
        if (request.name() == null || request.name().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name is required");
        UserAccount user = users.findByEmailIgnoreCase(email).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        user.name = request.name().trim();
        return view(users.save(user));
    }

    @GetMapping("/internal/users/by-id/{id}")
    public UserView byId(@PathVariable Long id, @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        requireInternal(token);
        return view(users.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found")));
    }

    @GetMapping("/internal/users/by-phone")
    public UserView byPhone(@RequestParam String phone, @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        requireInternal(token);
        return view(users.findByPhoneNumber(normalizePhone(phone)).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found")));
    }

    @GetMapping("/internal/users/ids")
    public List<Long> ids(@RequestHeader(value = "X-Internal-Token", required = false) String token) {
        requireInternal(token);
        return users.findAllByOrderByIdAsc().stream().map(user -> user.id).toList();
    }

    @GetMapping("/internal/users/exists/{id}")
    public boolean exists(@PathVariable Long id, @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        requireInternal(token);
        return users.existsById(id);
    }

    @PostMapping("/internal/users/lookup")
    public RecipientView lookupInternal(@RequestHeader(value = "X-Internal-Token", required = false) String token,
                                        @RequestBody InternalLookup request) {
        requireInternal(token);
        UserAccount self = current(request.email());
        String phone = normalizePhone(request.phone());
        if (phone.length() != 10) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a 10-digit phone number");
        UserAccount recipient = users.findByPhoneNumber(phone).orElseGet(() -> createDemoRecipient(phone, request.contactName()));
        if (self.id.equals(recipient.id)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You cannot transfer money to yourself");
        return new RecipientView(recipient.id, recipient.name,
                "••••••" + recipient.phoneNumber.substring(Math.max(0, recipient.phoneNumber.length() - 4)));
    }

    @GetMapping("/internal/admin/users")
    public List<UserView> internalAdminUsers(@RequestHeader(value = "X-Internal-Token", required = false) String token) {
        requireInternal(token);
        return adminUsers();
    }

    @PutMapping("/internal/admin/users/{userId}/role")
    public UserView internalUpdateRole(@RequestHeader(value = "X-Internal-Token", required = false) String token,
                                       @PathVariable Long userId, @RequestParam String actorEmail,
                                       @RequestParam String role) {
        requireInternal(token);
        return updateRole(actorEmail, userId, role);
    }

    private UserAccount createDemoRecipient(String phone, String contactName) {
        String name = contactName == null || contactName.isBlank() ? "Demo recipient · " + phone.substring(6) : contactName.trim();
        if (name.length() > 120) name = name.substring(0, 120);
        UserAccount recipient = new UserAccount(name, "recipient+" + phone + "@payflow.demo", phone, "!DEMO_RECIPIENT_ONLY!");
        recipient.kycStatus = "DEMO";
        try { return users.saveAndFlush(recipient); }
        catch (org.springframework.dao.DataIntegrityViolationException duplicate) {
            return users.findByPhoneNumber(phone).orElseThrow(() -> duplicate);
        }
    }

    private UserAccount current(String email) {
        return users.findByEmailIgnoreCase(email).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));
    }
    private AuthResponse response(UserAccount user) { return new AuthResponse(jwt.create(user), view(user)); }
    private UserView view(UserAccount user) { return new UserView(user.id, user.name, user.email, user.role, user.kycStatus, user.phoneNumber); }
    private String normalizePhone(String value) {
        String digits = value.replaceAll("\\D", "");
        if (digits.startsWith("91") && digits.length() == 12) digits = digits.substring(2);
        return digits;
    }
    private void requireInternal(String value) {
        byte[] expected = internalToken.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (value == null || !java.security.MessageDigest.isEqual(expected, value.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Internal service authentication required");
    }

    public record RegisterRequest(@NotBlank @Size(max=120) String name, @NotBlank @Email @Size(max=254) String email,
                                  @NotBlank @Size(min=8,max=72) String password,
                                  @NotBlank @Pattern(regexp="^(?:\\+91)?[6-9][0-9]{9}$") String phoneNumber) {}
    public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) {}
    public record ProfileRequest(String name) {}
    public record UserView(Long id, String name, String email, String role, String kycStatus, String phoneNumber) {}
    public record RecipientView(Long id, String name, String phoneNumber) {}
    public record AuthResponse(String token, UserView user) {}
    public record InternalLookup(String email, String phone, String contactName) {}
}
