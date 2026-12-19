package com.playflow.user;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class UserJwtServiceTest {
    @Test
    void tokenCarriesStableUserIdAndRoleForOtherServices() {
        UserAccount account = new UserAccount("Onkar", "onkar@example.test", "9876543210", "hash");
        account.id = 42L;
        account.role = "ADMIN";
        UserJwtService service = new UserJwtService("local-development-secret-key-change-before-deployment-2026", 60_000);

        var claims = service.claims(service.create(account));

        assertEquals("onkar@example.test", claims.getSubject());
        assertEquals(42, ((Number) claims.get("userId")).longValue());
        assertEquals("ADMIN", claims.get("role", String.class));
    }
}
