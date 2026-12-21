package com.mediq.notification;

import com.mediq.auth.CurrentUser;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {
    private final NotificationService service;

    public NotificationController(NotificationService service) { this.service = service; }

    @GetMapping
    public List<NotificationService.NotificationDto> list(Authentication auth) {
        return service.list(CurrentUser.from(auth).id());
    }

    @PostMapping("/{id}/read")
    public ResponseEntity<Void> markRead(@PathVariable Long id, Authentication auth) {
        service.markRead(CurrentUser.from(auth).id(), id);
        return ResponseEntity.noContent().build();
    }
}
