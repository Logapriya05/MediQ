package com.mediq.schedule;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;

public interface DoctorScheduleRepository extends JpaRepository<DoctorSchedule, Long> {
    List<DoctorSchedule> findByDoctorIdOrderByWeekdayAscStartTimeAsc(Long doctorId);

    List<DoctorSchedule> findByDoctorIdInOrderByStartTimeAsc(Collection<Long> doctorIds);

    @Modifying
    @Query("delete from DoctorSchedule s where s.doctorId = :doctorId")
    void deleteAllForDoctor(Long doctorId);
}
