package com.playflow.wallet;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/internal/wallets")
public class WalletInternalController {
    private final WalletCommandService wallets;
    private final byte[] expectedToken;

    public WalletInternalController(WalletCommandService wallets, @Value("${app.internal-token}") String token) {
        this.wallets = wallets;
        this.expectedToken = token.getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping("/provision")
    public WalletCommandService.WalletView provision(@RequestHeader(value = "X-Internal-Token", required = false) String token,
                                                     @RequestBody ProvisionRequest request) {
        requireInternal(token);
        return wallets.provision(request.userId());
    }

    @GetMapping("/users/{userId}")
    public WalletCommandService.WalletView balance(@RequestHeader(value = "X-Internal-Token", required = false) String token,
                                                   @PathVariable Long userId) {
        requireInternal(token);
        return wallets.balance(userId);
    }

    @GetMapping("/users/{userId}/ledger")
    public java.util.List<WalletCommandService.LedgerEntryView> ledger(@RequestHeader(value = "X-Internal-Token", required = false) String token,
                                                                     @PathVariable Long userId) {
        requireInternal(token);
        return wallets.ledger(userId);
    }

    @PostMapping("/reserve")
    public WalletCommandService.WalletView reserve(@RequestHeader("X-Internal-Token") String token,
                                                   @RequestBody WalletCommandService.TransferCommand command) {
        requireInternal(token);
        return wallets.reserve(command);
    }

    @PostMapping("/settle")
    public WalletCommandService.WalletView settle(@RequestHeader("X-Internal-Token") String token,
                                                 @RequestBody WalletCommandService.ResolutionCommand command) {
        requireInternal(token);
        return wallets.settle(command);
    }

    @PostMapping("/release")
    public WalletCommandService.WalletView release(@RequestHeader("X-Internal-Token") String token,
                                                  @RequestBody WalletCommandService.ResolutionCommand command) {
        requireInternal(token);
        return wallets.release(command);
    }

    @PostMapping("/change")
    public WalletCommandService.WalletView change(@RequestHeader("X-Internal-Token") String token,
                                                 @RequestBody WalletCommandService.ChangeCommand command) {
        requireInternal(token);
        return wallets.change(command);
    }

    @GetMapping("/reconciliation")
    public WalletCommandService.ReconciliationReport reconciliation(@RequestHeader("X-Internal-Token") String token) {
        requireInternal(token);
        return wallets.reconcile();
    }

    private void requireInternal(String token) {
        if (token == null || !MessageDigest.isEqual(expectedToken, token.getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Internal service authentication required");
    }

    public record ProvisionRequest(Long userId) {}
}
