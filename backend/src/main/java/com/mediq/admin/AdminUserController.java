package com.mediq.admin;

import com.mediq.admin.UserAdminService.UserAdminView;
import com.mediq.auth.CurrentUser;
import com.mediq.auth.Role;
import com.mediq.auth.User;
import com.mediq.common.PageResponse;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUserController {
    private final UserAdminService service;

    public AdminUserController(UserAdminService service) { this.service = service; }

    @GetMapping
    public PageResponse<UserAdminView> list(@RequestParam(required = false) Role role,
                                            @RequestParam(required = false) User.Status status,
                                            @RequestParam(required = false) String q,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "50") int size, Authentication auth) {
        return service.list(CurrentUser.from(auth).id(), role, status, q, page, size);
    }

    @PostMapping("/{userId}/disable")
    public UserAdminView disable(@PathVariable Long userId, Authentication auth) {
        return service.disable(CurrentUser.from(auth).id(), userId);
    }

    @PostMapping("/{userId}/enable")
    public UserAdminView enable(@PathVariable Long userId, Authentication auth) {
        return service.enable(CurrentUser.from(auth).id(), userId);
    }
}
