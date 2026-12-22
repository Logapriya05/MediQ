package com.mediq.schedule;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface ScheduleExceptionRepository extends JpaRepository<ScheduleException, Long> {
    @Query("""
            select e from ScheduleException e
            where e.doctorId = :doctorId and e.startAt < :to and e.endAt > :from
            order by e.startAt
            """)
    List<ScheduleException> findOverlapping(Long doctorId, Instant from, Instant to);

    @Query("select e from ScheduleException e where e.doctorId in :doctorIds and e.startAt < :to and e.endAt > :from")
    List<ScheduleException> findOverlapping(Collection<Long> doctorIds, Instant from, Instant to);

    List<ScheduleException> findByDoctorIdAndEndAtAfterOrderByStartAt(Long doctorId, Instant after);
}
