package com.mediq.payment;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

/** hex(HMAC-SHA256(secret, message)), the scheme Razorpay uses for webhooks. */
final class HmacSignature {
    private HmacSignature() {}

    static String sign(String secret, String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC unavailable", e);
        }
    }

    /** False for a missing signature or an unset secret, so a misconfigured server accepts nothing. */
    static boolean matches(String secret, String message, String signature) {
        if (secret == null || secret.isBlank() || signature == null || signature.isBlank()) return false;
        byte[] expected = sign(secret, message).getBytes(StandardCharsets.US_ASCII);
        byte[] actual = signature.trim().toLowerCase().getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, actual); // constant time: no timing side channel
    }
}
