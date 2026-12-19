package com.playflow.payment;

import com.playflow.payment.PaymentModels.*;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class PaymentController {
    private final PaymentWorkflowService payments;
    private final JwtIdentity jwt;

    PaymentController(PaymentWorkflowService payments, JwtIdentity jwt) {
        this.payments = payments;
        this.jwt = jwt;
    }

    @PostMapping({"/payments", "/payments/transfer"})
    public PaymentView transfer(@RequestHeader(value = "Authorization", required = false) String auth,
                                @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                @RequestBody TransferRequest body) {
        return payments.transfer(jwt.parse(auth).userId(), body, key);
    }

    @GetMapping("/payments/user/{userId}")
    public List<PaymentView> list(@RequestHeader(value = "Authorization", required = false) String auth,
                                  @PathVariable long userId) {
        long actor = jwt.parse(auth).userId();
        if (actor != userId) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only view your own payments");
        return payments.list(actor);
    }

    @GetMapping({"/payments/{id}", "/payments/status/{id}"})
    public PaymentView get(@RequestHeader(value = "Authorization", required = false) String auth,
                           @PathVariable String id) {
        return payments.get(id, jwt.parse(auth).userId());
    }

    @PostMapping("/payments/{id}/retry")
    public PaymentView retry(@RequestHeader(value = "Authorization", required = false) String auth,
                             @PathVariable String id) {
        return payments.retry(id, jwt.parse(auth).userId());
    }

    @GetMapping("/payments/{id}/reconciliation")
    public PaymentReconciliationView paymentReconciliation(@RequestHeader(value = "Authorization", required = false) String auth,
                                                           @PathVariable String id) {
        return payments.reconciliationDetail(id, jwt.parse(auth).userId());
    }

    @GetMapping("/transactions/{id}/events")
    public List<JourneyView> journey(@RequestHeader(value = "Authorization", required = false) String auth,
                                     @PathVariable String id) {
        return payments.journey(id, jwt.parse(auth).userId());
    }

    @GetMapping("/transactions/{id}/recovery")
    public RecoveryView recovery(@RequestHeader(value = "Authorization", required = false) String auth,
                                 @PathVariable String id) {
        return payments.recovery(id, jwt.parse(auth).userId());
    }

    @GetMapping("/wallet/{userId}")
    public WalletView wallet(@RequestHeader(value = "Authorization", required = false) String auth,
                             @PathVariable long userId) {
        long actor = jwt.parse(auth).userId();
        if (actor != userId) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only view your own wallet");
        return payments.wallet(actor);
    }

    @GetMapping("/wallet/ledger")
    public List<LedgerEntryView> ledger(@RequestHeader(value = "Authorization", required = false) String auth) {
        return payments.ledger(jwt.parse(auth).userId());
    }

    @PostMapping("/wallet/deposit")
    public WalletView deposit(@RequestHeader(value = "Authorization", required = false) String auth,
                              @RequestHeader(value = "Idempotency-Key", required = false) String key,
                              @RequestBody ChangeRequest body) {
        return payments.change(jwt.parse(auth).userId(), body.amount(), true, key);
    }

    @PostMapping("/wallet/withdraw")
    public WalletView withdraw(@RequestHeader(value = "Authorization", required = false) String auth,
                               @RequestHeader(value = "Idempotency-Key", required = false) String key,
                               @RequestBody ChangeRequest body) {
        return payments.change(jwt.parse(auth).userId(), body.amount(), false, key);
    }

    @GetMapping("/dashboard")
    public DashboardView dashboard(@RequestHeader(value = "Authorization", required = false) String auth) {
        return payments.dashboard(jwt.parse(auth).userId());
    }

    @GetMapping("/admin/payments")
    public List<PaymentView> adminPayments(@RequestHeader(value = "Authorization", required = false) String auth) {
        requireAdmin(auth);
        return payments.adminList();
    }

    @GetMapping("/admin/reconciliation")
    public PaymentWorkflowService.ReconciliationReport reconciliation(@RequestHeader(value = "Authorization", required = false) String auth) {
        requireAdmin(auth);
        return payments.reconcile();
    }

    private void requireAdmin(String auth) {
        if (!"ADMIN".equals(jwt.parse(auth).role()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Administrator access required");
    }
}
