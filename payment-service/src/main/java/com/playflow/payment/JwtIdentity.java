package com.playflow.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class JwtIdentity {
    private static final Map<String, String> HMAC_ALGORITHMS = Map.of(
            "HS256", "HmacSHA256",
            "HS384", "HmacSHA384",
            "HS512", "HmacSHA512"
    );

    private final byte[] secret;
    private final ObjectMapper mapper;

    public JwtIdentity(@Value("${app.jwt.secret}") String secret, ObjectMapper mapper) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.mapper = mapper;
    }

    public Identity parse(String auth) {
        try {
            if (auth == null || !auth.startsWith("Bearer ")) throw new IllegalArgumentException();
            String[] p = auth.substring(7).split("\\.");
            if (p.length != 3) throw new IllegalArgumentException();
            var header = mapper.readTree(Base64.getUrlDecoder().decode(p[0]));
            String jcaAlg = HMAC_ALGORITHMS.get(header.path("alg").asText(""));
            if (jcaAlg == null) throw new IllegalArgumentException();
            Mac mac = Mac.getInstance(jcaAlg);
            mac.init(new SecretKeySpec(secret, jcaAlg));
            byte[] sig = mac.doFinal((p[0] + "." + p[1]).getBytes(StandardCharsets.US_ASCII));
            if (!MessageDigest.isEqual(sig, Base64.getUrlDecoder().decode(p[2]))) throw new IllegalArgumentException();
            var claims = mapper.readTree(Base64.getUrlDecoder().decode(p[1]));
            if (claims.path("exp").asLong(0) <= System.currentTimeMillis() / 1000) throw new IllegalArgumentException();
            long id = claims.path("userId").asLong(0);
            if (id <= 0) throw new IllegalArgumentException();
            return new Identity(id, claims.path("role").asText("USER"));
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Valid sign-in required");
        }
    }

    public record Identity(long userId, String role) {}
}
