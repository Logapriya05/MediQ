package com.mediq.appointment;

import com.mediq.auth.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class BookingPolicyController {
    private final BookingPolicyService service;

    public BookingPolicyController(BookingPolicyService service) { this.service = service; }

    /** For every signed-in user: the UI explains the rules with it. The services enforce them. */
    @GetMapping("/booking-policy")
    public BookingPolicy current() { return service.current(); }

    @PutMapping("/admin/booking-policy")
    public BookingPolicy update(@Valid @RequestBody BookingPolicy req, Authentication auth) {
        return service.update(CurrentUser.from(auth).id(), req);
    }
}
