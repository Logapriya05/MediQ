package com.mediq.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.time.Duration;

/** Runs after Spring Security, so a signed-in caller is known by user id and cannot dodge the limit by changing IP. */
@Component
public class RateLimitInterceptor implements HandlerInterceptor, WebMvcConfigurer {
    private final RateLimiter limiter;

    public RateLimitInterceptor(RateLimiter limiter) { this.limiter = limiter; }

    @Override
    public void addInterceptors(InterceptorRegistry registry) { registry.addInterceptor(this); }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (handler instanceof HandlerMethod method) {
            RateLimited rule = method.getMethodAnnotation(RateLimited.class);
            if (rule != null) {
                String caller = request.getUserPrincipal() != null
                        ? "user:" + request.getUserPrincipal().getName() : "ip:" + request.getRemoteAddr();
                limiter.acquire(rule.name() + "|" + caller, rule.limit(), Duration.ofSeconds(rule.windowSeconds()));
            }
        }
        return true;
    }
}
