package com.mediq.security;

import com.mediq.IntegrationTestBase;
import com.mediq.auth.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Each test uses its own client IPs, because the counters live as long as the application context. */
@TestPropertySource(properties = "mediq.rate-limit.enabled=true")
class RateLimitIT extends IntegrationTestBase {
    @Autowired MockMvc mvc;

    private ResultActions login(String email, String password, String ip) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .with(r -> { r.setRemoteAddr(ip); return r; })
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }

    @Test
    void loginIsLimitedPerIp() throws Exception {
        for (int i = 0; i < 20; i++) login("nobody" + i + "@test", "x", "10.0.0.1").andExpect(status().isUnauthorized());
        login("nobody@test", "x", "10.0.0.1").andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After")).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        login("nobody@test", "x", "10.0.0.2").andExpect(status().isUnauthorized());
    }

    @Test
    void repeatedWrongPasswordsLockTheAccountEvenFromManyIps() throws Exception {
        patient("victim@test");
        patient("fine@test");
        for (int i = 0; i < 10; i++) login("victim@test", "wrong", "10.1.0." + i).andExpect(status().isUnauthorized());
        login("Victim@test", "Password1!", "10.1.1.1").andExpect(status().isTooManyRequests());
        login("fine@test", "Password1!", "10.1.1.1").andExpect(status().isOk());
    }

    @Test
    void successfulLoginClearsEarlierMistakes() throws Exception {
        patient("clumsy@test");
        for (int round = 0; round < 2; round++) {
            for (int i = 0; i < 9; i++) login("clumsy@test", "wrong", "10.2." + round + "." + i).andExpect(status().isUnauthorized());
            login("clumsy@test", "Password1!", "10.2.9." + round).andExpect(status().isOk());
        }
    }

    @Test
    void bookingIsLimitedPerUserNotPerIp() throws Exception {
        User a = patient("a@test");
        User b = patient("b@test");
        for (int i = 0; i < 10; i++) book(a).andExpect(status().isBadRequest());
        book(a).andExpect(status().isTooManyRequests());
        book(b).andExpect(status().isBadRequest());
    }

    /** An invalid body still counts; what matters here is only whether the limiter lets the request through. */
    private ResultActions book(User u) throws Exception {
        return mvc.perform(post("/api/v1/appointments").header("Authorization", bearer(u))
                .contentType(MediaType.APPLICATION_JSON).content("{}"));
    }
}
