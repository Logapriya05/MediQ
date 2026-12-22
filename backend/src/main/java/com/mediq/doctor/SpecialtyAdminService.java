package com.mediq.doctor;

import com.mediq.audit.AuditService;
import com.mediq.common.ApiException;
import com.mediq.doctor.DoctorDtos.SpecialtyDto;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Unique names and "still in use" are enforced by the database; this class turns violations into clear errors. */
@Service
public class SpecialtyAdminService {
    private final SpecialtyRepository specialties;
    private final AuditService audit;

    public SpecialtyAdminService(SpecialtyRepository specialties, AuditService audit) {
        this.specialties = specialties;
        this.audit = audit;
    }

    @Transactional
    public SpecialtyDto create(Long adminId, String name) {
        Specialty s = save(new Specialty(name.trim()));
        audit.record(adminId, "SPECIALTY_CREATED", "SPECIALTY", s.getId(), "name=" + s.getName());
        return SpecialtyDto.from(s);
    }

    /** Doctors refer to the id, so their profiles show the new name at once. */
    @Transactional
    public SpecialtyDto rename(Long adminId, Long id, String name) {
        Specialty s = find(id);
        String before = s.getName();
        s.setName(name.trim());
        save(s);
        audit.record(adminId, "SPECIALTY_RENAMED", "SPECIALTY", id, "from=" + before + ",to=" + s.getName());
        return SpecialtyDto.from(s);
    }

    @Transactional
    public void delete(Long adminId, Long id) {
        Specialty s = find(id);
        try {
            specialties.delete(s);
            specialties.flush();
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("SPECIALTY_IN_USE", "Doctors are registered under this specialty, so it cannot be deleted");
        }
        audit.record(adminId, "SPECIALTY_DELETED", "SPECIALTY", id, "name=" + s.getName());
    }

    private Specialty find(Long id) {
        return specialties.findById(id).orElseThrow(() -> ApiException.notFound("Specialty"));
    }

    private Specialty save(Specialty s) {
        try {
            return specialties.saveAndFlush(s);
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("SPECIALTY_EXISTS", "A specialty with this name already exists");
        }
    }
}
