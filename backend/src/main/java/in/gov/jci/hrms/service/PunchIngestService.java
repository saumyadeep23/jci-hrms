package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.PunchOutcome;
import in.gov.jci.hrms.dto.PunchSubmission;
import in.gov.jci.hrms.entity.DeviceApprovalStatus;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.MobilePunch;
import in.gov.jci.hrms.entity.RegisteredDevice;
import in.gov.jci.hrms.entity.ReviewStatus;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.MobilePunchRepository;
import in.gov.jci.hrms.repository.RegisteredDeviceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The ONE punch pipeline (online punches and offline sync both end here). For an authenticated employee and a submission it decides, in a fixed order:
 *
 *  1. idempotency - a repeated client key returns the ORIGINAL outcome (never a second punch);
 *  2. employee state - an inactive employee's punch is refused (REJECTED, evidence kept);
 *  3. device identity - a device is trusted only when it is registered to THIS employee and APPROVED (server-side binding); a revoked device is always refused;
 *  4. clock trust - skew/future/sequence are recorded as FLAGS (the timestamp is never rewritten); an impossible future clock is refused;
 *  5. face verification - probe vs enrolled template against the DB threshold; failure/missing template fails safe when the policy requires it;
 *  6. duplicate protection - a same-type repeat inside the DB window is ignored; the database unique indexes are the final guard against races;
 *  7. geofence (existing behaviour - outside is FLAGGED, not refused) and shift attribution of the business date.
 *
 * A refused punch is stored with review_status REJECTED and a stable code (never silently discarded) and never counts toward First-In/Last-Out. Nothing biometric is stored,
 * logged or audited here - only the verification RESULT and score.
 */
@Service
@Transactional(readOnly = true)
public class PunchIngestService {

    private static final Logger log = LoggerFactory.getLogger(PunchIngestService.class);
    private static final Set<EmployeeStatus> PUNCHING_STATUSES = Set.of(EmployeeStatus.ACTIVE, EmployeeStatus.ON_PROBATION, EmployeeStatus.ON_LEAVE, EmployeeStatus.SUSPENDED);

    private final MobilePunchRepository punchRepository;
    private final EmployeeRepository employeeRepository;
    private final RegisteredDeviceRepository deviceRepository;
    private final GeofenceService geofenceService;
    private final FaceTemplateService faceTemplateService;
    private final AttendancePolicyService policyService;
    private final PunchAttributionService attributionService;
    private final AttendanceAuditService auditService;
    private final AttendanceAggregationService aggregationService;
    private final Clock clock;

    @Autowired
    public PunchIngestService(MobilePunchRepository punchRepository, EmployeeRepository employeeRepository, RegisteredDeviceRepository deviceRepository,
                              GeofenceService geofenceService, FaceTemplateService faceTemplateService, AttendancePolicyService policyService,
                              PunchAttributionService attributionService, AttendanceAuditService auditService, AttendanceAggregationService aggregationService) {
        this(punchRepository, employeeRepository, deviceRepository, geofenceService, faceTemplateService, policyService, attributionService, auditService,
                aggregationService, Clock.systemUTC());
    }

    PunchIngestService(MobilePunchRepository punchRepository, EmployeeRepository employeeRepository, RegisteredDeviceRepository deviceRepository,
                       GeofenceService geofenceService, FaceTemplateService faceTemplateService, AttendancePolicyService policyService,
                       PunchAttributionService attributionService, AttendanceAuditService auditService, AttendanceAggregationService aggregationService, Clock clock) {
        this.punchRepository = punchRepository;
        this.employeeRepository = employeeRepository;
        this.deviceRepository = deviceRepository;
        this.geofenceService = geofenceService;
        this.faceTemplateService = faceTemplateService;
        this.policyService = policyService;
        this.attributionService = attributionService;
        this.auditService = auditService;
        this.aggregationService = aggregationService;
        this.clock = clock;
    }

    /** {@code offline} marks an offline-sync event (the client timestamp is then legitimately old, so it is not skew-flagged). */
    @Transactional
    public PunchOutcome ingest(Long employeeId, PunchSubmission s, boolean offline, AttendancePolicyService.Policy policy) {
        Employee employee = employeeRepository.findById(employeeId).orElseThrow(() -> new EmployeeNotFoundException(employeeId));
        String source = offline ? "OFFLINE_SYNC" : "ONLINE";

        // 1. idempotency
        if (s.clientUuid() != null) {
            Optional<MobilePunch> existing = punchRepository.findByEmployeeIdAndClientUuid(employeeId, s.clientUuid());
            if (existing.isPresent()) {
                return duplicate(employee, existing.get(), "IDEMPOTENT_REPLAY", source);
            }
        }
        Instant received = clock.instant();

        // 2. employee state
        if (!PUNCHING_STATUSES.contains(employee.getStatus())) {
            return reject(employee, s, source, received, "EMPLOYEE_INACTIVE", null, "VERIFICATION_SKIPPED", null, null);
        }

        // 3. device identity
        List<String> flags = new ArrayList<>();
        RegisteredDevice device = null;
        if (s.deviceId() != null && !s.deviceId().isBlank()) {
            Optional<RegisteredDevice> bound = deviceRepository.findByEmployeeIdAndDeviceIdentifier(employeeId, s.deviceId());
            if (bound.isPresent()) {
                DeviceApprovalStatus st = bound.get().getStatus();
                if (st == DeviceApprovalStatus.REVOKED || st == DeviceApprovalStatus.SUSPENDED || st == DeviceApprovalStatus.REJECTED) {
                    String code = switch (st) {
                        case SUSPENDED -> "DEVICE_SUSPENDED";
                        case REJECTED -> "DEVICE_REJECTED";
                        default -> "DEVICE_REVOKED";
                    };
                    return reject(employee, s, source, received, code, bound.get().getId(), "VERIFICATION_SKIPPED", null, null);
                }
                if (st == DeviceApprovalStatus.APPROVED) {
                    device = bound.get();
                } else if (policy.deviceBindingRequired()) {
                    return reject(employee, s, source, received, "DEVICE_NOT_APPROVED", bound.get().getId(), "VERIFICATION_SKIPPED", null, null);
                } else {
                    flags.add("DEVICE_PENDING_REVIEW");
                }
            } else if (policy.deviceBindingRequired()) {
                return reject(employee, s, source, received, "DEVICE_NOT_REGISTERED", null, "VERIFICATION_SKIPPED", null, null);
            } else {
                flags.add("UNREGISTERED_DEVICE");
            }
        } else if (policy.deviceBindingRequired()) {
            return reject(employee, s, source, received, "DEVICE_REQUIRED", null, "VERIFICATION_SKIPPED", null, null);
        }

        // 4. clock trust: record, never rewrite
        long skewSeconds = Duration.between(s.punchTime(), received).getSeconds();
        if (-skewSeconds > policy.futureRejectSeconds()) {
            return reject(employee, s, source, received, "CLIENT_CLOCK_AHEAD", device == null ? null : device.getId(), "VERIFICATION_SKIPPED", null, (int) clampSkew(skewSeconds));
        }
        if (-skewSeconds > policy.clockSkewFlagSeconds()) {
            flags.add("FUTURE_TIMESTAMP");
        } else if (!offline && Math.abs(skewSeconds) > policy.clockSkewFlagSeconds()) {
            flags.add("CLOCK_SKEW");
        }
        if (device != null && s.deviceSequence() != null && punchRepository
                .existsByRegisteredDeviceIdAndDeviceSequenceGreaterThanAndClientCapturedAtLessThan(device.getId(), s.deviceSequence(), s.punchTime())) {
            flags.add("SEQUENCE_REGRESSION");
        }

        // 5. face verification
        FaceTemplateService.Verification verification = null;
        String verificationResult = "NOT_PERFORMED";
        boolean probeSupplied = s.faceProbe() != null && !s.faceProbe().isBlank();
        if (probeSupplied || policy.faceRequired()) {
            verification = faceTemplateService.verify(employeeId, s.faceProbe(), policy.faceThreshold());
            verificationResult = verification.result().name();
            boolean requiredButMissing = policy.faceRequired() && !probeSupplied;
            if (requiredButMissing) {
                return reject(employee, s, source, received, verification.result() == FaceTemplateService.Result.TEMPLATE_MISSING ? "FACE_TEMPLATE_MISSING"
                        : "FACE_VERIFICATION_REQUIRED", device == null ? null : device.getId(), verificationResult, verification.score(), (int) clampSkew(skewSeconds));
            }
            switch (verification.result()) {
                case MATCHED -> { }
                case MISMATCH -> {
                    return reject(employee, s, source, received, "FACE_MISMATCH", device == null ? null : device.getId(), verificationResult, verification.score(), (int) clampSkew(skewSeconds));
                }
                case TEMPLATE_MISSING -> {
                    if (policy.faceRequired()) {
                        return reject(employee, s, source, received, "FACE_TEMPLATE_MISSING", device == null ? null : device.getId(), verificationResult, null, (int) clampSkew(skewSeconds));
                    }
                    flags.add("FACE_TEMPLATE_MISSING");
                }
                case PROBE_INVALID -> {
                    return reject(employee, s, source, received, "FACE_PROBE_INVALID", device == null ? null : device.getId(), verificationResult, null, (int) clampSkew(skewSeconds));
                }
            }
        } else {
            flags.add("FACE_NOT_VERIFIED");
        }

        // 6. duplicate protection (window); the unique indexes remain the guard against a concurrent race
        Duration window = Duration.ofSeconds(policy.duplicateWindowSeconds());
        Optional<MobilePunch> near = punchRepository.findFirstByEmployeeIdAndPunchTypeAndReviewStatusNotAndPunchTimeBetweenOrderByPunchTimeDesc(
                employeeId, s.punchType(), ReviewStatus.REJECTED, s.punchTime().minus(window), s.punchTime().plus(window));
        if (near.isPresent()) {
            return duplicate(employee, near.get(), "DUPLICATE_WITHIN_WINDOW", source);
        }

        // 7. geofence (existing rule) + attribution
        boolean withinGeofence = geofenceService.isWithinGeofence(employee, s.latitude(), s.longitude());
        boolean flagged = !withinGeofence || flags.stream().anyMatch(f -> !f.equals("FACE_NOT_VERIFIED"));
        MobilePunch punch = new MobilePunch(employee, s.punchTime(), s.punchType(), s.latitude(), s.longitude(), withinGeofence,
                flagged ? ReviewStatus.FLAGGED_FOR_REVIEW : ReviewStatus.VALID);
        fillEvidence(punch, s, source, received, device == null ? null : device.getId(), verificationResult, verification == null ? null : verification.score(), (int) clampSkew(skewSeconds));
        punch.setSuspicionFlags(flags.isEmpty() ? null : String.join(",", flags));
        punch.setAttendanceDate(attributionService.attribute(employeeId, s.punchTime(), policy.shiftMarginMinutes()));

        MobilePunch saved = punchRepository.saveAndFlush(punch);
        auditService.record("PUNCH_ACCEPTED", employeeId, employeeId, saved.getAttendanceDate(), "MOBILE_PUNCH", String.valueOf(saved.getId()), "ACCEPTED",
                source + " " + saved.getPunchType() + (saved.getSuspicionFlags() == null ? "" : " flags=" + saved.getSuspicionFlags()));
        scheduleDailyAttendanceSync(employeeId, saved.getAttendanceDate());
        return PunchOutcome.accepted(saved);
    }

    /** Read-only lookup used by the isolated facade after a concurrent unique-index race. */
    public Optional<MobilePunch> findByClientKey(Long employeeId, UUID clientUuid) {
        return punchRepository.findByEmployeeIdAndClientUuid(employeeId, clientUuid);
    }

    /**
     * Used by BiometricAttendanceGateService for an 8-point-gate denial that happens BEFORE this
     * pipeline is ever reached - same MobilePunch evidence/audit shape as an in-pipeline rejection
     * (ReviewStatus.REJECTED, a stable rejectionCode, never counted as attendance), so "log denied
     * attempts without recording attendance" has exactly one code path, not two.
     */
    @Transactional
    public PunchOutcome rejectPreGate(Long employeeId, PunchSubmission s, String code, Long registeredDeviceId) {
        Employee employee = employeeRepository.findById(employeeId).orElseThrow(() -> new EmployeeNotFoundException(employeeId));
        // "ONLINE" - mobile_punches.source's CHECK constraint has a fixed catalogue (ck_mobile_punches_source) and the biometric
        // gate's own denial is, mechanically, still an online submission that was refused before reaching this pipeline.
        return reject(employee, s, "ONLINE", clock.instant(), code, registeredDeviceId, "NOT_PERFORMED", null, null);
    }

    private PunchOutcome duplicate(Employee employee, MobilePunch original, String code, String source) {
        auditService.record("PUNCH_DUPLICATE_IGNORED", employee.getId(), employee.getId(), original.getAttendanceDate(), "MOBILE_PUNCH", String.valueOf(original.getId()), code, source);
        return PunchOutcome.duplicate(original, code);
    }

    private PunchOutcome reject(Employee employee, PunchSubmission s, String source, Instant received, String code, Long deviceRowId, String verificationResult,
                                BigDecimal score, Integer skew) {
        boolean skipped = "VERIFICATION_SKIPPED".equals(verificationResult);
        MobilePunch evidence = new MobilePunch(employee, s.punchTime(), s.punchType(), s.latitude(), s.longitude(), false, ReviewStatus.REJECTED);
        fillEvidence(evidence, s, source, received, deviceRowId, skipped ? "NOT_PERFORMED" : verificationResult, score,
                skew != null ? skew : (int) clampSkew(Duration.between(s.punchTime(), received).getSeconds()));
        evidence.setRejectionCode(code);
        evidence.setAttendanceDate(s.punchTime().atZone(PunchAttributionService.ZONE).toLocalDate());
        MobilePunch saved = punchRepository.saveAndFlush(evidence);
        auditService.record("PUNCH_REJECTED", employee.getId(), employee.getId(), saved.getAttendanceDate(), "MOBILE_PUNCH", String.valueOf(saved.getId()), code, source + " " + saved.getPunchType());
        return PunchOutcome.rejected(saved, code);
    }

    private void fillEvidence(MobilePunch p, PunchSubmission s, String source, Instant received, Long deviceRowId, String verificationResult, BigDecimal score, Integer skew) {
        p.setClientUuid(s.clientUuid());
        p.setAccuracyMeters(s.accuracyMeters());
        p.setDeviceId(s.deviceId());
        p.setPhotoS3Key(s.photoS3Key());
        p.setClientCapturedAt(s.punchTime());
        p.setServerReceivedAt(received);
        p.setClockSkewSeconds(skew);
        p.setClientUtcOffsetMinutes(s.utcOffsetMinutes());
        p.setDeviceSequence(s.deviceSequence());
        p.setSource(source);
        p.setRegisteredDeviceId(deviceRowId);
        p.setVerificationResult(verificationResult);
        p.setVerificationScore(score);
    }

    private static long clampSkew(long seconds) {
        return Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, seconds));
    }

    /**
     * Re-evaluates the punch's business date after commit, in its own transaction (a re-read under READ COMMITTED must see the punch). Best-effort: a failure here never
     * fails or rolls back the punch - the daily result is a re-runnable projection of the evidence. A punch landing in an already FINALISED period is picked up by
     * AttendanceAggregationService, which raises the single canonical correction requirement instead of touching the snapshot.
     */
    private void scheduleDailyAttendanceSync(Long employeeId, LocalDate attendanceDate) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            syncDaily(employeeId, attendanceDate);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                syncDaily(employeeId, attendanceDate);
            }
        });
    }

    private void syncDaily(Long employeeId, LocalDate attendanceDate) {
        try {
            aggregationService.evaluateDay(employeeId, attendanceDate, "LATE_PUNCH");
        } catch (RuntimeException e) {
            log.warn("Could not sync daily_attendance for employee {} on {} after punch: {}", employeeId, attendanceDate, e.getMessage());
        }
    }
}
