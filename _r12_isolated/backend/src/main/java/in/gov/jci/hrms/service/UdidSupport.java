package in.gov.jci.hrms.service;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Unique Disability ID handling. The UDID is a sensitive personal identifier: it is normalised (trimmed, upper-cased) before
 * validation and storage, validated exactly against {@code ^[A-Z]{2}\d{16}$} (18 characters), masked wherever it must be
 * shown outside the single-employee HR form, and never written to an audit snapshot.
 */
public final class UdidSupport {

    public static final int MAX_LENGTH = 18;
    public static final String MESSAGE = "UDID must be 2 letters followed by 16 digits (18 characters, e.g. AB1234567890123456).";

    private static final Pattern FORMAT = Pattern.compile("^[A-Z]{2}\\d{16}$");

    private UdidSupport() {
    }

    /** Trim + upper-case; blank becomes null. Does not validate. */
    public static String normalise(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed.toUpperCase(Locale.ROOT);
    }

    public static boolean isValid(String normalised) {
        return normalised != null && normalised.length() <= MAX_LENGTH && FORMAT.matcher(normalised).matches();
    }

    /** Short one-way fingerprint (first 10 hex chars of SHA-256) for audit snapshots: proves "set / changed / cleared" without revealing the value. Null for null. */
    public static String fingerprint(String udid) {
        if (udid == null) return null;
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(udid.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 5; i++) hex.append(String.format("%02x", digest[i]));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** "AB••••••••••••3456" - for logs and any place a broad view must acknowledge the UDID without exposing it. */
    public static String mask(String udid) {
        if (udid == null || udid.length() < 6) return udid == null ? null : "••••";
        return udid.substring(0, 2) + "•".repeat(udid.length() - 6) + udid.substring(udid.length() - 4);
    }
}
