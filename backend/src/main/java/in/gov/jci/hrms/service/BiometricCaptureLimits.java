package in.gov.jci.hrms.service;

import java.util.Base64;

/**
 * Shared payload/media-type bounds for anything carrying raw biometric capture bytes into a vendor
 * seam (liveness frame burst, CompreFace probe image) - one place so the limits enforced by
 * {@link in.gov.jci.hrms.dto.BiometricPunchVerifyRequest}'s bean-validation annotations and the
 * providers' own defensive re-checks cannot drift apart. Deliberately conservative: these are still
 * images from a phone camera, not video, so megabyte-scale single frames are already generous.
 */
final class BiometricCaptureLimits {

    private BiometricCaptureLimits() {
    }

    static final int MIN_LIVENESS_FRAMES = 1;
    static final int MAX_LIVENESS_FRAMES = 8;
    /** Per-frame cap on the DECODED byte size (~1.5MB) - comfortably above a compressed phone-camera JPEG still. */
    static final int MAX_FRAME_BYTES = 1_500_000;
    /** Cap on the decoded probe image CompreFace receives - same order of magnitude as a single liveness frame. */
    static final int MAX_PROBE_IMAGE_BYTES = 1_500_000;

    enum MediaType { JPEG, PNG, UNKNOWN }

    /** Sniffs the magic bytes only - never trusts a claimed content-type the client didn't actually send one of. */
    static MediaType sniff(byte[] data) {
        if (data == null || data.length < 4) {
            return MediaType.UNKNOWN;
        }
        if ((data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8) {
            return MediaType.JPEG;
        }
        if ((data[0] & 0xFF) == 0x89 && data[1] == 0x50 && data[2] == 0x4E && data[3] == 0x47) {
            return MediaType.PNG;
        }
        return MediaType.UNKNOWN;
    }

    /** Decodes base64 and enforces the size + media-type bounds in one place; returns null on ANY violation (fail-closed - callers never distinguish "bad base64" from "wrong type" from "too big", they just deny). */
    static byte[] decodeBoundedImage(String base64, int maxBytes) {
        if (base64 == null || base64.isBlank()) {
            return null;
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (decoded.length == 0 || decoded.length > maxBytes) {
            return null;
        }
        if (sniff(decoded) == MediaType.UNKNOWN) {
            return null;
        }
        return decoded;
    }
}
