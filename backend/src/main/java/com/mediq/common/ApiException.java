package com.mediq.common;

import org.springframework.http.HttpStatus;

/** A business error with a stable machine-readable code, rendered as RFC 7807 Problem Details. */
public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() { return status; }
    public String getCode() { return code; }

    public static ApiException notFound(String what) {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", what + " not found");
    }

    public static ApiException forbidden() {
        return new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You are not allowed to access this resource");
    }

    /** Everything a doctor can do starts with an admin's approval. Until then only the own profile can be read. */
    public static ApiException doctorNotApproved() {
        return new ApiException(HttpStatus.FORBIDDEN, "DOCTOR_NOT_APPROVED", "An admin has to approve your profile first");
    }

    public static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }

    public static ApiException badRequest(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }
}
