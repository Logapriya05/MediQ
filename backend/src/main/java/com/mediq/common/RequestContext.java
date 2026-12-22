package com.mediq.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Fields attached to every log line written while a request is handled (SLF4J's MDC). RequestLogFilter sets the
 * request id and clears both; the user id is added here, because the caller is only known after Spring Security ran.
 */
@Component
public class RequestContext implements HandlerInterceptor, WebMvcConfigurer {
    public static final String REQUEST_ID = "requestId";
    public static final String USER_ID = "userId";

    /** Null outside a request, for example in a background job. */
    public static String requestId() { return MDC.get(REQUEST_ID); }

    @Override
    public void addInterceptors(InterceptorRegistry registry) { registry.addInterceptor(this).order(-1); }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (request.getUserPrincipal() != null) MDC.put(USER_ID, request.getUserPrincipal().getName());
        return true;
    }
}
