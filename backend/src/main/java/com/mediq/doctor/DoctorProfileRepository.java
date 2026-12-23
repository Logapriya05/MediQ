package com.mediq.doctor;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface DoctorProfileRepository extends JpaRepository<DoctorProfile, Long> {

    /** Public discovery: approved doctors with an active account, optional specialty, name and weekday filters. */
    @EntityGraph(attributePaths = {"user", "specialty"})
    @Query("""
            select d from DoctorProfile d
            where d.approvalStatus = com.mediq.doctor.ApprovalStatus.APPROVED
              and d.user.status = com.mediq.auth.User$Status.ACTIVE
              and (:specialtyId is null or d.specialty.id = :specialtyId)
              and lower(d.user.fullName) like concat('%', :name, '%') escape '\\'
            """)
    Page<DoctorProfile> search(Long specialtyId, String name, Pageable pageable);

    /** Like search, but only doctors who take bookings and work on this weekday. The caller then checks for a free slot. */
    @EntityGraph(attributePaths = {"user", "specialty"})
    @Query("""
            select d from DoctorProfile d
            where d.approvalStatus = com.mediq.doctor.ApprovalStatus.APPROVED
              and d.user.status = com.mediq.auth.User$Status.ACTIVE
              and d.acceptingAppointments = true
              and (:specialtyId is null or d.specialty.id = :specialtyId)
              and lower(d.user.fullName) like concat('%', :name, '%') escape '\\'
              and exists (select 1 from DoctorSchedule s where s.doctorId = d.userId and s.weekday = :weekday)
            """)
    List<DoctorProfile> findWorkingOn(Long specialtyId, String name, int weekday, Sort sort);

    @EntityGraph(attributePaths = {"user", "specialty"})
    @Query("select d from DoctorProfile d where d.userId = :id")
    Optional<DoctorProfile> findWithDetails(Long id);

    @EntityGraph(attributePaths = {"user", "specialty"})
    Page<DoctorProfile> findByApprovalStatus(ApprovalStatus status, Pageable pageable);

    @EntityGraph(attributePaths = {"user", "specialty"})
    @Query("select d from DoctorProfile d order by d.userId")
    Page<DoctorProfile> findAllWithDetails(Pageable pageable);

    long countByApprovalStatus(ApprovalStatus status);

    boolean existsByUserIdAndApprovalStatus(Long userId, ApprovalStatus status);
}
