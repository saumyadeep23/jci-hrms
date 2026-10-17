package in.gov.jci.hrms.service;

/**
 * Seam for gate check #8 ("mobile app/device integrity attestation passes") - server-side
 * verification of Android Play Integrity / Apple App Attest (or equivalent), and the signal used
 * to deny or route for review a rooted/jailbroken/emulated/debugged/modified/integrity-failed
 * device. No vendor is wired in this codebase - {@link UnavailableAttestationProvider} is the only
 * implementation shipped, and it always DENIES (fail-closed). Supplying a real vendor means adding
 * a {@code @Component @Primary @Profile("!test")} bean of this interface, named so it supersedes
 * the stub - document that seam (API credentials, package/bundle id allow-list, nonce binding) in
 * docs/security/BIOMETRIC_DEVICE_GATE.md rather than hand-rolling verification here.
 */
public interface AttestationProvider {

    enum Platform { ANDROID_PLAY_INTEGRITY, APPLE_APP_ATTEST }

    /** {@code attestationToken} is the opaque token the platform SDK produced; {@code nonce} binds it to this specific challenge/session (replay protection). */
    record AttestationRequest(Long employeeId, Long registeredDeviceId, Platform platform, String attestationToken, String nonce) {
    }

    record AttestationResult(boolean passed, String reasonCode) {
        public static AttestationResult deny(String reasonCode) {
            return new AttestationResult(false, reasonCode);
        }
    }

    AttestationResult verify(AttestationRequest request);
}
