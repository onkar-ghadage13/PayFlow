package com.playflow.user;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:user-test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.hikari.connection-init-sql=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "app.internal-token=test-internal-token",
        "app.jwt.secret=test-jwt-secret-must-be-at-least-32-characters-long"
})
class UserServiceIntegrationTest {
    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Test
    void registrationLoginProfileInternalLookupAndAuthChecksWork() throws Exception {
        String registerBody = """
                {"name":"Asha Mehta","email":"asha@payflow.test","password":"Password123","phoneNumber":"9876543210"}
                """;
        String registerResponse = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.user.email").value("asha@payflow.test"))
                .andReturn().getResponse().getContentAsString();

        JsonNode auth = json.readTree(registerResponse);
        String token = auth.get("token").asText();
        long userId = auth.get("user").get("id").asLong();

        // Duplicate registration must return 409 Conflict
        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody))
                .andExpect(status().isConflict());

        // Login with valid credentials succeeds
        mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"asha@payflow.test","password":"Password123"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty());

        // Invalid password returns 401
        mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"asha@payflow.test","password":"wrong"}
                                """))
                .andExpect(status().isUnauthorized());

        // Unauthenticated profile read returns 401
        mvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized());

        // Authenticated profile read and update work
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Asha Mehta"));

        mvc.perform(put("/api/users/me")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Asha M."}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Asha M."));

        // Admin endpoint rejects regular USER with 403
        mvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());

        // Internal endpoints allow valid X-Internal-Token and reject missing/wrong token
        mvc.perform(get("/api/internal/users/exists/" + userId))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/internal/users/exists/" + userId)
                        .header("X-Internal-Token", "test-internal-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").value(true));

        mvc.perform(post("/api/internal/users/lookup")
                        .header("X-Internal-Token", "test-internal-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"asha@payflow.test","phone":"9123456789","contactName":"Rahul"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Rahul"));
    }
}
