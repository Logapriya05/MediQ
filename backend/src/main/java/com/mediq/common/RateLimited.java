package com.mediq.common;

import java.lang.annotation.*;

/** Limits calls per signed-in user, or per client IP when nobody is signed in. Applied by RateLimitInterceptor. */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimited {
    /** Endpoints with the same name share one budget. */
    String name();
    int limit();
    int windowSeconds();
}
