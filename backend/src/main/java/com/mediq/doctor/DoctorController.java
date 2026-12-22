package com.mediq.doctor;

import com.mediq.auth.CurrentUser;
import com.mediq.common.PageResponse;
import com.mediq.doctor.DoctorDtos.*;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class DoctorController {
    private final DoctorService service;

    public DoctorController(DoctorService service) { this.service = service; }

    @GetMapping("/specialties")
    public List<SpecialtyDto> specialties() { return service.specialties(); }

    /** With a date, only doctors who still have a free slot on it. */
    @GetMapping("/doctors")
    public PageResponse<DoctorSummary> search(@RequestParam(required = false) Long specialty,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                              @RequestParam(required = false) String name,
                                              @RequestParam(defaultValue = "NAME") DoctorSort sort,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "20") int size) {
        return service.search(specialty, name, date, sort, page, size);
    }

    @GetMapping("/doctors/{doctorId}")
    public DoctorDetail detail(@PathVariable Long doctorId) { return service.publicDetail(doctorId); }

    @GetMapping("/doctor/profile")
    public DoctorDetail ownProfile(Authentication auth) { return service.ownProfile(CurrentUser.from(auth).id()); }

    @PatchMapping("/doctor/profile")
    public DoctorDetail updateOwnProfile(@Valid @RequestBody UpdateDoctorProfileRequest req, Authentication auth) {
        return service.updateOwnProfile(CurrentUser.from(auth).id(), req);
    }
}
