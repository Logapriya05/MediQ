package com.mediq.admin;

import com.mediq.auth.CurrentUser;
import com.mediq.doctor.DoctorDtos.SpecialtyDto;
import com.mediq.doctor.SpecialtyAdminService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Reading the list is public: GET /api/v1/specialties. */
@RestController
@RequestMapping("/api/v1/admin/specialties")
public class AdminSpecialtyController {
    public record SpecialtyRequest(@NotBlank @Size(max = 80) String name) {}

    private final SpecialtyAdminService service;

    public AdminSpecialtyController(SpecialtyAdminService service) { this.service = service; }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SpecialtyDto create(@Valid @RequestBody SpecialtyRequest req, Authentication auth) {
        return service.create(CurrentUser.from(auth).id(), req.name());
    }

    @PutMapping("/{id}")
    public SpecialtyDto rename(@PathVariable Long id, @Valid @RequestBody SpecialtyRequest req, Authentication auth) {
        return service.rename(CurrentUser.from(auth).id(), id, req.name());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id, Authentication auth) {
        service.delete(CurrentUser.from(auth).id(), id);
    }
}
