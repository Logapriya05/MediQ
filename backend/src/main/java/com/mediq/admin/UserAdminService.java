package com.mediq.admin;

import com.mediq.appointment.AppointmentRepository;
import com.mediq.appointment.AppointmentRepository.UserCount;
import com.mediq.audit.AuditService;
import com.mediq.auth.Role;
import com.mediq.auth.User;
import com.mediq.auth.UserRepository;
import com.mediq.common.ApiException;
import com.mediq.common.PageResponse;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class UserAdminService {
    /** No phone, address or date of birth: an admin does not need them to manage accounts. */
    public record UserAdminView(Long id, String fullName, String email, Role role, User.Status status, Instant createdAt,
                                Instant disabledAt, Instant erasedAt, long upcomingAppointments) {}

    private final UserRepository users;
    private final AppointmentRepository appointments;
    private final AuditService audit;
    private final Clock clock;

    public UserAdminService(UserRepository users, AppointmentRepository appointments, AuditService audit, Clock clock) {
        this.users = users;
        this.appointments = appointments;
        this.audit = audit;
        this.clock = clock;
    }

    /** Shows names and emails of patients, so each look is audited (without the search text, which may be a name). */
    @Transactional
    public PageResponse<UserAdminView> list(Long adminId, Role role, User.Status status, String text, int page, int size) {
        audit.record(adminId, "ADMIN_VIEWED_USERS", "USER", null, "page=" + page);
        var pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100));
        var result = users.search(role, status, text == null ? "" : text.trim().toLowerCase(Locale.ROOT), pageable);
        Map<Long, Long> upcoming = upcoming(result.map(User::getId).getContent());
        return PageResponse.of(result.map(u -> view(u, upcoming)));
    }

    /**
     * Blocks sign-in and existing tokens (ActiveAccountValidator) and hides a doctor from patients. Booked appointments
     * stay: disabling can be undone, but a cancellation with refund cannot. The view says how many there are.
     */
    @Transactional
    public UserAdminView disable(Long adminId, Long userId) {
        User u = find(userId);
        if (u.getRole() == Role.ADMIN) {
            throw ApiException.conflict("ADMIN_PROTECTED", "Admin accounts cannot be disabled here, so nobody can lock out every admin");
        }
        if (u.isActive()) {
            u.disable(clock.instant());
            audit.record(adminId, "USER_DISABLED", "USER", userId, "role=" + u.getRole());
        }
        return view(u, upcoming(List.of(userId)));
    }

    @Transactional
    public UserAdminView enable(Long adminId, Long userId) {
        User u = find(userId);
        if (u.getErasedAt() != null) {
            throw ApiException.conflict("ACCOUNT_ERASED", "The personal data of this account was erased, so it cannot be used again");
        }
        if (!u.isActive()) {
            u.enable();
            audit.record(adminId, "USER_ENABLED", "USER", userId, "role=" + u.getRole());
        }
        return view(u, upcoming(List.of(userId)));
    }

    private User find(Long id) { return users.findById(id).orElseThrow(() -> ApiException.notFound("User")); }

    /** Ids are either patients or doctors, so the two results never share a key. */
    private Map<Long, Long> upcoming(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        Instant now = clock.instant();
        return Stream.concat(appointments.countUpcomingByPatient(ids, now).stream(), appointments.countUpcomingByDoctor(ids, now).stream())
                .collect(Collectors.toMap(UserCount::getUserId, UserCount::getTotal));
    }

    private static UserAdminView view(User u, Map<Long, Long> upcoming) {
        return new UserAdminView(u.getId(), u.getFullName(), u.getEmail(), u.getRole(), u.getStatus(), u.getCreatedAt(),
                u.getDisabledAt(), u.getErasedAt(), upcoming.getOrDefault(u.getId(), 0L));
    }
}
