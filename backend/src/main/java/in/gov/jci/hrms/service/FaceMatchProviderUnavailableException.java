package in.gov.jci.hrms.service;

/**
 * Thrown by a {@link FaceMatchProvider} implementation that talks to an external vendor (e.g.
 * {@code CompreFaceFaceMatchProvider}) when the vendor itself cannot be reached or returns a
 * malformed/indeterminate response - distinct from a genuine {@code MISMATCH}/{@code PROBE_INVALID}
 * verdict. {@link FaceTemplateService.Result} is a closed enum shared with the general punch
 * pipeline (which never needs an "unavailable" state, since {@link EmbeddingCosineFaceMatchProvider}
 * is in-house math that cannot be "down"); rather than widen that enum for one vendor seam, the
 * CompreFace provider signals unavailability with this exception, which
 * {@link BiometricAttendanceGateService} catches and denies with {@code FACE_MATCH_PROVIDER_UNAVAILABLE}.
 * Always fail-closed: never let this escape as an unhandled 500 past the gate.
 */
public class FaceMatchProviderUnavailableException extends RuntimeException {

    public FaceMatchProviderUnavailableException(String message) {
        super(message);
    }

    public FaceMatchProviderUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
