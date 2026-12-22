package com.mediq.doctor;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface DoctorProfileRepository extends JpaRepository<DoctorProfile, Long> {

    /** Public discovery: approved doctors with an active account, optional specialty and weekday filters. */
    @EntityGraph(attributePaths = {"user", "specialty"})
    @Query("""
            select d from DoctorProfile d
            where d.approvalStatus = com.mediq.doctor.ApprovalStatus.APPROVED
              and d.user.status = com.mediq.auth.User$Status.ACTIVE
              and (:specialtyId is null or d.specialty.id = :specialtyId)
              and (:weekday is null or exists (
                    select 1 from DoctorSchedule s where s.doctorId = d.userId and s.weekday = :weekday))
            order by d.user.fullName
            """)
    Page<DoctorProfile> search(Long specialtyId, Integer weekday, Pageable pageable);

    @EntityGraph(attributePaths = {"user", "specialty"})
    @Query("select d from DoctorProfile d where d.userId = :id")
    Optional<DoctorProfile> findWithDetails(Long id);

    @EntityGraph(attributePaths = {"user", "specialty"})
    Page<DoctorProfile> findByApprovalStatus(ApprovalStatus status, Pageable pageable);

    @EntityGraph(attributePaths = {"user", "specialty"})
    @Query("select d from DoctorProfile d order by d.userId")
    Page<DoctorProfile> findAllWithDetails(Pageable pageable);

    long countByApprovalStatus(ApprovalStatus status);
}
