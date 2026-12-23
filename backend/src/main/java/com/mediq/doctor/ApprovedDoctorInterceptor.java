package com.mediq.doctor;

import com.mediq.auth.CurrentUser;
import com.mediq.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Doctor functions work only for approved doctors. Covers the whole /doctor area, so a new endpoint there is closed by
 * default. Runs after Spring Security, which already made sure that the caller is a doctor. The status is read on each
 * request, so an approval or its withdrawal counts at once, not when the token expires.
 */
@Component
public class ApprovedDoctorInterceptor implements HandlerInterceptor, WebMvcConfigurer {
    private static final String OWN_PROFILE = "/api/v1/doctor/profile";

    private final DoctorProfileRepository doctors;

    public ApprovedDoctorInterceptor(DoctorProfileRepository doctors) { this.doctors = doctors; }

    @Override
    public void addInterceptors(InterceptorRegistry registry) { registry.addInterceptor(this).addPathPatterns("/api/v1/doctor/**"); }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        boolean readsOwnProfile = HttpMethod.GET.matches(request.getMethod())
                && OWN_PROFILE.equals(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
        if (readsOwnProfile) return true;
        Long id = CurrentUser.from((Authentication) request.getUserPrincipal()).id();
        if (!doctors.existsByUserIdAndApprovalStatus(id, ApprovalStatus.APPROVED)) throw ApiException.doctorNotApproved();
        return true;
    }
}
