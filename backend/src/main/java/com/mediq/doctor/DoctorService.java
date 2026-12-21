package com.mediq.doctor;

import com.mediq.audit.AuditService;
import com.mediq.common.ApiException;
import com.mediq.common.PageResponse;
import com.mediq.doctor.DoctorDtos.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
public class DoctorService {
    private final DoctorProfileRepository doctors;
    private final SpecialtyRepository specialties;
    private final AuditService audit;

    public DoctorService(DoctorProfileRepository doctors, SpecialtyRepository specialties, AuditService audit) {
        this.doctors = doctors;
        this.specialties = specialties;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<SpecialtyDto> specialties() {
        return specialties.findAllByOrderByNameAsc().stream().map(SpecialtyDto::from).toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<DoctorSummary> search(Long specialtyId, LocalDate date, int page, int size) {
        if (page < 0 || size < 1 || size > 50) {
            throw ApiException.badRequest("INVALID_PAGE", "page must be >= 0 and size between 1 and 50");
        }
        Integer weekday = date == null ? null : date.getDayOfWeek().getValue();
        return PageResponse.of(doctors.search(specialtyId, weekday, PageRequest.of(page, size)).map(DoctorSummary::from));
    }

    /** Public detail: unapproved doctors are invisible (404, not 403, to avoid leaking existence). */
    @Transactional(readOnly = true)
    public DoctorDetail publicDetail(Long doctorId) {
        DoctorProfile d = doctors.findWithDetails(doctorId)
                .filter(p -> p.getApprovalStatus() == ApprovalStatus.APPROVED)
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
        d.setApprovalStatus(status);
        audit.record(adminId, "DOCTOR_" + status.name(), "DOCTOR", doctorId, null);
        return DoctorAdminView.from(d);
    }

    @Transactional(readOnly = true)
    public PageResponse<DoctorAdminView> adminList(ApprovalStatus status, int page, int size) {
        var pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100));
        var result = status == null ? doctors.findAllWithDetails(pageable) : doctors.findByApprovalStatus(status, pageable);
        return PageResponse.of(result.map(DoctorAdminView::from));
    }
}
