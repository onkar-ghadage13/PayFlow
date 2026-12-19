package com.playflow.transaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class JwtIdentityTest {
    @Test
    void acceptsHs256AndHs384SignedUnexpiredUserTokensAndRejectsTampering() throws Exception {
        String secret = "local-development-secret-key-change-before-deployment-2026";
        JwtIdentity identity = new JwtIdentity(secret, new ObjectMapper());

        String hs256 = sign(secret, "HS256", "HmacSHA256", "{\"userId\":42,\"exp\":4102444800}");
        String hs384 = sign(secret, "HS384", "HmacSHA384", "{\"userId\":99,\"exp\":4102444800}");

        assertEquals(42L, identity.userId("Bearer " + hs256));
        assertEquals(99L, identity.userId("Bearer " + hs384));
        assertThrows(ResponseStatusException.class, () -> identity.userId("Bearer " + hs384 + "x"));
        assertThrows(ResponseStatusException.class, () -> identity.userId("Bearer " + encode("{\"alg\":\"none\"}") + "." + encode("{\"userId\":1,\"exp\":4102444800}") + "."));
    }

    private String sign(String secret, String alg, String jcaAlg, String claimsJson) throws Exception {
        String header = encode("{\"alg\":\"" + alg + "\",\"typ\":\"JWT\"}");
        String payload = encode(claimsJson);
        String unsigned = header + "." + payload;
        Mac mac = Mac.getInstance(jcaAlg);
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), jcaAlg));
        return unsigned + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(unsigned.getBytes(StandardCharsets.US_ASCII)));
    }

    private String encode(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }
}
