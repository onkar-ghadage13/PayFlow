package com.playflow.transaction;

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

    public long userId(String auth) {
        try {
            if (auth == null || !auth.startsWith("Bearer ")) throw new IllegalArgumentException();
            String[] p = auth.substring(7).split("\\.");
            if (p.length != 3) throw new IllegalArgumentException();
            var header = mapper.readTree(Base64.getUrlDecoder().decode(p[0]));
            String jcaAlg = HMAC_ALGORITHMS.get(header.path("alg").asText(""));
            if (jcaAlg == null) throw new IllegalArgumentException();
            Mac mac = Mac.getInstance(jcaAlg);
            mac.init(new SecretKeySpec(secret, jcaAlg));
            byte[] expected = mac.doFinal((p[0] + "." + p[1]).getBytes(StandardCharsets.US_ASCII));
            if (!MessageDigest.isEqual(expected, Base64.getUrlDecoder().decode(p[2]))) throw new IllegalArgumentException();
            var claims = mapper.readTree(Base64.getUrlDecoder().decode(p[1]));
            long exp = claims.path("exp").asLong(0);
            if (exp > 0 && exp <= System.currentTimeMillis() / 1000) throw new IllegalArgumentException();
            long id = claims.path("userId").asLong(claims.path("uid").asLong(0));
            if (id <= 0) throw new IllegalArgumentException();
            return id;
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Valid sign-in required");
        }
    }
}
