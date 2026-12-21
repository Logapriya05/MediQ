package com.mediq.payment;

/** The provider could not be reached or refused the call. The message is safe to store and log (no credentials). */
public class PaymentProviderException extends RuntimeException {
    public PaymentProviderException(String message, Throwable cause) { super(message, cause); }
}
