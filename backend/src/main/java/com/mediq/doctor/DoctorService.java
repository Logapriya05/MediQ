package com.mediq.doctor;

import com.mediq.audit.AuditService;
import com.mediq.common.ApiException;
import com.mediq.common.PageResponse;
import com.mediq.schedule.ScheduleService;
import com.mediq.doctor.DoctorDtos.*;
import com.mediq.notification.NotificationRequested;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class DoctorService {
    private final DoctorProfileRepository doctors;
    private final SpecialtyRepository specialties;
    private final AuditService audit;
    private final ScheduleService schedules;
    private final ApplicationEventPublisher events;

    public DoctorService(DoctorProfileRepository doctors, SpecialtyRepository specialties, AuditService audit,
                         ScheduleService schedules, ApplicationEventPublisher events) {
        this.doctors = doctors;
        this.specialties = specialties;
        this.audit = audit;
        this.schedules = schedules;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public List<SpecialtyDto> specialties() {
        return specialties.findAllByOrderByNameAsc().stream().map(SpecialtyDto::from).toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<DoctorSummary> search(Long specialtyId, String name, LocalDate date, DoctorSort sort, int page, int size) {
        if (page < 0 || size < 1 || size > 50) {
            throw ApiException.badRequest("INVALID_PAGE", "page must be >= 0 and size between 1 and 50");
        }
        String namePart = name == null ? "" : name.trim().toLowerCase(Locale.ROOT).replaceAll("([%_\\\\])", "\\\\$1");
        PageRequest pageable = PageRequest.of(page, size, sort.order());
        if (date == null) return PageResponse.of(doctors.search(specialtyId, namePart, pageable).map(DoctorSummary::from));

        // Free slots are computed, not stored, so this filter and its paging happen here instead of in SQL.
        List<DoctorProfile> working = doctors.findWorkingOn(specialtyId, namePart, date.getDayOfWeek().getValue(), sort.order());
        Set<Long> free = schedules.withFreeSlotOn(date, working);
        List<DoctorSummary> all = working.stream().filter(d -> free.contains(d.getUserId())).map(DoctorSummary::from).toList();
        int start = (int) Math.min(pageable.getOffset(), all.size());
        return PageResponse.of(new PageImpl<>(all.subList(start, Math.min(start + size, all.size())), pageable, all.size()));
    }

    /** Public detail: unapproved and disabled doctors are invisible (404, not 403, to avoid leaking existence). */
    @Transactional(readOnly = true)
    public DoctorDetail publicDetail(Long doctorId) {
        DoctorProfile d = doctors.findWithDetails(doctorId)
                .filter(DoctorProfile::isListed)
                .orElseThrow(() -> ApiException.notFound("Doctor"));
        return DoctorDetail.from(d);
    }

    @Transactional(readOnly = true)
    public DoctorDetail ownProfile(Long doctorId) {
        return DoctorDetail.from(doctors.findWithDetails(doctorId).orElseThrow(() -> ApiException.notFound("Doctor")));
    }

    @Transactional
    public DoctorDetail updateOwnProfile(Long doctorId, UpdateDoctorProfileRequest req) {
        DoctorProfile d = doctors.findWithDetails(doctorId).orElseThrow(() -> ApiException.notFound("Doctor"));
        if (req.about() != null) d.setAbout(req.about().trim());
        if (req.consultationFee() != null) d.setConsultationFee(req.consultationFee());
        if (req.addressLine1() != null) d.setAddressLine1(req.addressLine1().trim());
        if (req.addressLine2() != null) d.setAddressLine2(req.addressLine2().trim());
        if (req.acceptingAppointments() != null) d.setAcceptingAppointments(req.acceptingAppointments());
        audit.record(doctorId, "DOCTOR_PROFILE_UPDATED", "DOCTOR", doctorId, null);
        return DoctorDetail.from(d);
    }

    @Transactional
    public DoctorAdminView setApproval(Long adminId, Long doctorId, ApprovalStatus status) {
        DoctorProfile d = doctors.findWithDetails(doctorId).orElseThrow(() -> ApiException.notFound("Doctor"));
        boolean changed = d.getApprovalStatus() != status;
        d.setApprovalStatus(status);
        audit.record(adminId, "DOCTOR_" + status.name(), "DOCTOR", doctorId, null);
        if (changed) events.publishEvent(new NotificationRequested(doctorId, "DOCTOR_" + status.name(), d.isApproved()
                ? "Your profile was approved. Set your working hours so that patients can book you."
                : "Your profile was not approved. Patients cannot see or book you."));
        return DoctorAdminView.from(d);
    }

    @Transactional(readOnly = true)
    public PageResponse<DoctorAdminView> adminList(ApprovalStatus status, int page, int size) {
        var pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100));
        var result = status == null ? doctors.findAllWithDetails(pageable) : doctors.findByApprovalStatus(status, pageable);
        return PageResponse.of(result.map(DoctorAdminView::from));
    }
}
