package com.mediq.auth;

import com.mediq.auth.AuthDtos.*;
import com.mediq.common.RateLimited;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class AuthController {
    private final AuthService service;

    public AuthController(AuthService service) { this.service = service; }

    @PostMapping("/auth/register")
    @RateLimited(name = "register", limit = 10, windowSeconds = 3600)
    @ResponseStatus(HttpStatus.CREATED)
    public TokenResponse register(@Valid @RequestBody RegisterPatientRequest req) {
        return service.registerPatient(req);
    }

    @PostMapping("/auth/register-doctor")
    @RateLimited(name = "register", limit = 10, windowSeconds = 3600)
    @ResponseStatus(HttpStatus.CREATED)
    public TokenResponse registerDoctor(@Valid @RequestBody RegisterDoctorRequest req) {
        return service.registerDoctor(req);
    }

    @PostMapping("/auth/login")
    @RateLimited(name = "login", limit = 20, windowSeconds = 60)
    public TokenResponse login(@Valid @RequestBody LoginRequest req) {
        return service.login(req);
    }

    @GetMapping("/me")
    public MeResponse me(Authentication auth) {
        return service.me(CurrentUser.from(auth).id());
    }

    @PatchMapping("/me")
    public MeResponse updateMe(@Valid @RequestBody UpdateMeRequest req, Authentication auth) {
        return service.updateMe(CurrentUser.from(auth).id(), req);
    }
}
