package com.mediq.payment;

/** The provider could not be reached or refused the call. The message is safe to store and log (no credentials). */
public class PaymentProviderException extends RuntimeException {
    private final String code;

    public PaymentProviderException(String message, Throwable cause) { this(message, "", cause); }

    public PaymentProviderException(String message, String code, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    /** The provider's own error code, or empty. */
    public String code() { return code; }
}
