package com.mediq.admin;

import com.mediq.appointment.AppointmentDtos.AppointmentDto;
import com.mediq.appointment.AppointmentRepository;
import com.mediq.appointment.AppointmentService;
import com.mediq.appointment.AppointmentStatus;
import com.mediq.audit.AuditEvent;
import com.mediq.audit.AuditEventRepository;
import com.mediq.auth.CurrentUser;
import com.mediq.auth.Role;
import com.mediq.auth.UserRepository;
import com.mediq.common.PageResponse;
import com.mediq.doctor.ApprovalStatus;
import com.mediq.doctor.DoctorDtos.DoctorAdminView;
import com.mediq.doctor.DoctorProfileRepository;
import com.mediq.doctor.DoctorService;
import com.mediq.payment.RefundService;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

/** Everything under /api/v1/admin requires ROLE_ADMIN (see SecurityConfig). */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {
    private final DoctorService doctorService;
    private final AppointmentService appointmentService;
    private final AuditEventRepository auditEvents;
    private final UserRepository users;
    private final DoctorProfileRepository doctors;
    private final AppointmentRepository appointments;
    private final RefundService refundService;

    public AdminController(DoctorService doctorService, AppointmentService appointmentService,
                           AuditEventRepository auditEvents, UserRepository users,
                           DoctorProfileRepository doctors, AppointmentRepository appointments,
                           RefundService refundService) {
        this.doctorService = doctorService;
        this.appointmentService = appointmentService;
        this.auditEvents = auditEvents;
        this.users = users;
        this.doctors = doctors;
        this.appointments = appointments;
        this.refundService = refundService;
    }

    @GetMapping("/doctors")
    public PageResponse<DoctorAdminView> doctors(@RequestParam(required = false) ApprovalStatus status,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "50") int size) {
        return doctorService.adminList(status, page, size);
    }

    @PostMapping("/doctors/{doctorId}/approve")
    public DoctorAdminView approve(@PathVariable Long doctorId, Authentication auth) {
        return doctorService.setApproval(CurrentUser.from(auth).id(), doctorId, ApprovalStatus.APPROVED);
    }

    @PostMapping("/doctors/{doctorId}/reject")
    public DoctorAdminView reject(@PathVariable Long doctorId, Authentication auth) {
        return doctorService.setApproval(CurrentUser.from(auth).id(), doctorId, ApprovalStatus.REJECTED);
    }

    @GetMapping("/appointments")
    public PageResponse<AppointmentDto> appointments(@RequestParam(defaultValue = "0") int page,
                                                     @RequestParam(defaultValue = "50") int size, Authentication auth) {
        return appointmentService.listAll(CurrentUser.from(auth), page, size);
    }

    @PostMapping("/appointments/{appointmentId}/retry-refund")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void retryRefund(@PathVariable Long appointmentId, Authentication auth) {
        refundService.retry(CurrentUser.from(auth).id(), appointmentId);
    }

    public record AuditEventDto(Long id, Long actorId, String action, String entityType, Long entityId,
                                String metadata, Instant createdAt) {
        static AuditEventDto from(AuditEvent e) {
            return new AuditEventDto(e.getId(), e.getActorId(), e.getAction(), e.getEntityType(), e.getEntityId(),
                    e.getMetadata(), e.getCreatedAt());
        }
    }

    @GetMapping("/audit-events")
    @Transactional(readOnly = true)
    public PageResponse<AuditEventDto> audit(@RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "50") int size) {
        var pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100));
        return PageResponse.of(auditEvents.findAllByOrderByCreatedAtDesc(pageable).map(AuditEventDto::from));
    }

    public record DashboardDto(long patients, long approvedDoctors, long pendingDoctors,
                               long confirmedAppointments, long pendingPaymentAppointments, long completedAppointments) {}

    /** Real counts from the database (no placeholder metrics). */
    @GetMapping("/dashboard")
    @Transactional(readOnly = true)
    public DashboardDto dashboard() {
        return new DashboardDto(users.countByRole(Role.PATIENT),
                doctors.countByApprovalStatus(ApprovalStatus.APPROVED),
                doctors.countByApprovalStatus(ApprovalStatus.PENDING),
                appointments.countByStatus(AppointmentStatus.CONFIRMED),
                appointments.countByStatus(AppointmentStatus.PENDING_PAYMENT),
                appointments.countByStatus(AppointmentStatus.COMPLETED));
    }
}
