package com.mediq.monitoring;

import com.mediq.common.RequestContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.event.Level;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Gives every request an id (in each of its log lines, in the response header and in error bodies) and writes one
 * summary line when it ends. Runs before Spring Security, so refused requests are covered too.
 * Query strings, bodies, emails and IP addresses are never logged.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLogFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(RequestLogFilter.class);
    private static final String HEADER = "X-Request-Id";
    /** Only plain ids are accepted from outside, so a caller cannot put arbitrary text into the logs. */
    private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9-]{8,64}");

    private final RequestStats stats;

    public RequestLogFilter(RequestStats stats) { this.stats = stats; }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String incoming = req.getHeader(HEADER);
        String id = incoming != null && VALID_ID.matcher(incoming).matches() ? incoming : UUID.randomUUID().toString();
        MDC.put(RequestContext.REQUEST_ID, id);
        res.setHeader(HEADER, id);
        long start = System.nanoTime();
        int status = HttpServletResponse.SC_INTERNAL_SERVER_ERROR; // what the client gets if the chain throws
        try {
            chain.doFilter(req, res);
            status = res.getStatus();
        } finally {
            finish(req, status, Duration.ofNanos(System.nanoTime() - start));
            MDC.remove(RequestContext.REQUEST_ID);
            MDC.remove(RequestContext.USER_ID);
        }
    }

    private void finish(HttpServletRequest req, int status, Duration took) {
        // The host calls the health check every few seconds: that is not traffic.
        boolean noise = req.getRequestURI().startsWith("/actuator") || req.getMethod().equals("OPTIONS");
        if (!noise) stats.record(status, took);
        Level level = status >= 500 ? Level.WARN : noise ? Level.DEBUG : Level.INFO;
        log.atLevel(level)
                .addKeyValue("http.request.method", req.getMethod())
                .addKeyValue("url.path", req.getRequestURI())
                .addKeyValue("http.response.status_code", status)
                .addKeyValue("durationMs", took.toMillis())
                .log("{} {} -> {} in {} ms", req.getMethod(), req.getRequestURI(), status, took.toMillis());
    }
}
