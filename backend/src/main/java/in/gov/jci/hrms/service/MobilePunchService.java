package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.DailyAttendanceSummaryResponse;
import in.gov.jci.hrms.dto.MobilePunchRequest;
import in.gov.jci.hrms.dto.MobilePunchResponse;
import in.gov.jci.hrms.dto.PunchOutcome;
import in.gov.jci.hrms.dto.PunchSubmission;
import in.gov.jci.hrms.entity.MobilePunch;
import in.gov.jci.hrms.entity.PunchType;
import in.gov.jci.hrms.entity.ReviewStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.exception.PunchRejectedException;
import in.gov.jci.hrms.repository.MobilePunchRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class MobilePunchService {

    /** All employees are physically in India (ap-south-1/JCI's own offices) - punches are grouped/displayed in IST regardless of which UTC offset the submitting device's clock happened to be in. */
    private static final ZoneId DISPLAY_ZONE = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final MobilePunchRepository mobilePunchRepository;
    private final PunchSubmissionService punchSubmissionService;
    private final AttendancePolicyService policyService;
    private final Clock clock;

    /**
     * @Autowired is required here, not optional - with two constructors and neither marked, Spring can't pick one and falls back to looking for a no-arg constructor.
     */
    @Autowired
    public MobilePunchService(MobilePunchRepository mobilePunchRepository, PunchSubmissionService punchSubmissionService, AttendancePolicyService policyService) {
        this(mobilePunchRepository, punchSubmissionService, policyService, Clock.system(DISPLAY_ZONE));
    }

    /** Package-visible so tests can pin "today" - getMyHistory's day-enumeration is otherwise genuinely wall-clock-dependent. */
    MobilePunchService(MobilePunchRepository mobilePunchRepository, PunchSubmissionService punchSubmissionService, AttendancePolicyService policyService, Clock clock) {
        this.mobilePunchRepository = mobilePunchRepository;
        this.punchSubmissionService = punchSubmissionService;
        this.policyService = policyService;
        this.clock = clock;
    }

    /**
     * SEC-002 (docs/security/SEC_001_002_REMEDIATION.md): callerEmployeeId is the identity the controller resolved from the JWT. A request that names ANOTHER employee is
     * refused (AccessDenied) unless the caller is explicitly permitted to act on behalf of others - which the self-service endpoint never is. The punch itself is then run
     * through the single pipeline (PunchIngestService): idempotency, device, clock, face, duplicate, geofence, attribution. A refused punch is stored as REJECTED evidence
     * and surfaced as a stable PunchRejectedException code; this method does NOT roll that evidence back.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public MobilePunchResponse create(MobilePunchRequest request, Long callerEmployeeId, boolean onBehalfOfOthersPermitted) {
        if (!onBehalfOfOthersPermitted && request.employeeId() != null && callerEmployeeId != null
                && !request.employeeId().equals(callerEmployeeId)) {
            throw new AccessDeniedException(
                    "Not authorized to record attendance for employee " + request.employeeId() + " on behalf of another employee");
        }
        Long targetEmployeeId = onBehalfOfOthersPermitted && request.employeeId() != null ? request.employeeId() : callerEmployeeId;
        if (targetEmployeeId == null) {
            throw new BusinessRuleViolationException(
                    "employeeId was not supplied and could not be resolved from the caller's identity");
        }
        if (!onBehalfOfOthersPermitted && !targetEmployeeId.equals(callerEmployeeId)) {
            throw new AccessDeniedException(
                    "Not authorized to record attendance for employee " + targetEmployeeId + " on behalf of another employee");
        }

        // A browser camera/photo or face embedding is never sufficient evidence for biometric
        // attendance. These must go through BiometricPunchController, which enforces approved
        // enrolment, approved mobile device, a signed one-time challenge, PAD/liveness, face
        // match and platform attestation. Keeping this guard at the legacy/general endpoint
        // prevents a client from bypassing that gate by posting facial evidence here.
        if (hasText(request.photoS3Key()) || hasText(request.faceProbe())) {
            throw new BusinessRuleViolationException(
                    "BIOMETRIC_PUNCH_REQUIRES_SECURE_MOBILE_APP: facial attendance requires approved biometric registration and the HRMS mobile app");
        }

        UUID clientUuid = parseClientUuid(request.clientUuid());
        PunchSubmission submission = new PunchSubmission(clientUuid != null ? clientUuid : UUID.randomUUID(), request.punchTime(), request.punchType(),
                request.latitude(), request.longitude(), request.accuracyMeters(), request.deviceId(), request.photoS3Key(), request.deviceSequence(),
                request.utcOffsetMinutes(), request.faceProbe());
        PunchOutcome outcome = punchSubmissionService.submit(targetEmployeeId, submission, false, policyService.current());
        if (outcome.status() == PunchOutcome.Status.REJECTED) {
            throw new PunchRejectedException(outcome.code(), rejectionMessage(outcome.code()));
        }
        return MobilePunchResponse.from(outcome.punch());
    }

    static UUID parseClientUuid(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleViolationException("CLIENT_UUID_INVALID: the client idempotency key must be a UUID");
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /** Client-safe explanations; deliberately generic for identity refusals (no hint about what a template or another employee's device looks like). */
    static String rejectionMessage(String code) {
        return switch (code) {
            case "EMPLOYEE_INACTIVE" -> "This employee is not currently in service, so attendance cannot be recorded.";
            case "DEVICE_REVOKED" -> "This device has been revoked. Register a device and have it approved.";
            case "DEVICE_NOT_APPROVED" -> "This device is not yet approved for attendance.";
            case "DEVICE_NOT_REGISTERED", "DEVICE_REQUIRED" -> "Attendance must be recorded from a device registered to you.";
            case "CLIENT_CLOCK_AHEAD" -> "The device clock is ahead of the server; correct the device time and retry.";
            case "FACE_MISMATCH" -> "Face verification failed.";
            case "FACE_TEMPLATE_MISSING" -> "No face template is enrolled for you. Enrol before punching.";
            case "FACE_VERIFICATION_REQUIRED" -> "Face verification is required for attendance.";
            case "FACE_PROBE_INVALID" -> "The face verification data was not usable.";
            case "BIOMETRIC_PUNCH_REQUIRES_SECURE_MOBILE_APP" -> "Facial attendance requires approved biometric registration and the HRMS mobile app.";
            default -> "The punch was refused.";
        };
    }

    public MobilePunchResponse getById(Long id) {
        return MobilePunchResponse.from(findOrThrow(id));
    }

    public Page<MobilePunchResponse> list(Pageable pageable) {
        return mobilePunchRepository.findAll(pageable).map(MobilePunchResponse::from);
    }

    /**
     * Aggregates a month's raw punches into one row per calendar day, from day 1 through today (a future month/day hasn't happened yet, so it's simply not included rather than
     * being marked ABSENT). This is a descriptive, non-authoritative personal view; the authoritative daily result is daily_attendance. Rejected punches are excluded. Each present day
     * uses first IN and last OUT.
     */
    public List<DailyAttendanceSummaryResponse> getMyHistory(Long employeeId, int year, int month) {
        YearMonth yearMonth;
        try {
            yearMonth = YearMonth.of(year, month);
        } catch (DateTimeException e) {
            throw new BusinessRuleViolationException("Invalid year/month: " + year + "-" + month);
        }

        LocalDate today = LocalDate.now(clock);
        YearMonth currentYearMonth = YearMonth.from(today);
        if (yearMonth.isAfter(currentYearMonth)) {
            return List.of();
        }
        LocalDate lastDayToShow = yearMonth.equals(currentYearMonth) ? today : yearMonth.atEndOfMonth();

        Instant start = yearMonth.atDay(1).atStartOfDay(DISPLAY_ZONE).toInstant();
        Instant end = yearMonth.plusMonths(1).atDay(1).atStartOfDay(DISPLAY_ZONE).toInstant();

        List<MobilePunch> punches =
                mobilePunchRepository.findByEmployeeIdAndPunchTimeBetweenOrderByPunchTimeAsc(employeeId, start, end).stream()
                        .filter(p -> p.getReviewStatus() != ReviewStatus.REJECTED)
                        .toList();

        Map<LocalDate, List<MobilePunch>> byDate = punches.stream()
                .collect(Collectors.groupingBy(
                        p -> p.getPunchTime().atZone(DISPLAY_ZONE).toLocalDate(),
                        LinkedHashMap::new,
                        Collectors.toList()));

        List<DailyAttendanceSummaryResponse> result = new ArrayList<>();
        for (LocalDate date = yearMonth.atDay(1); !date.isAfter(lastDayToShow); date = date.plusDays(1)) {
            result.add(summarizeDay(date, byDate.getOrDefault(date, List.of())));
        }
        return result;
    }

    private DailyAttendanceSummaryResponse summarizeDay(LocalDate date, List<MobilePunch> dayPunches) {
        if (dayPunches.isEmpty()) {
            return new DailyAttendanceSummaryResponse(date, null, null, null, "ABSENT");
        }

        Optional<MobilePunch> firstIn = dayPunches.stream().filter(p -> p.getPunchType() == PunchType.IN).findFirst();
        Optional<MobilePunch> lastOut = dayPunches.stream()
                .filter(p -> p.getPunchType() == PunchType.OUT)
                .reduce((first, second) -> second);

        String inTime = firstIn.map(p -> formatTime(p.getPunchTime())).orElse(null);
        String outTime = lastOut.map(p -> formatTime(p.getPunchTime())).orElse(null);

        if (firstIn.isPresent() && lastOut.isPresent()) {
            Duration worked = Duration.between(firstIn.get().getPunchTime(), lastOut.get().getPunchTime());
            double hours = worked.toMinutes() / 60.0;
            String serviceHours = String.format("%.2f Hrs (%dh %dm)", hours, worked.toHours(), worked.toMinutesPart());
            return new DailyAttendanceSummaryResponse(date, inTime, outTime, serviceHours, "PRESENT");
        }
        // Punched in but not out yet (or, as an edge case, only an orphan OUT with no IN that day) - there's no complete pair to compute a duration from.
        return new DailyAttendanceSummaryResponse(date, inTime, outTime, "In Progress", "IN_PROGRESS");
    }

    private String formatTime(Instant instant) {
        return instant.atZone(DISPLAY_ZONE).toLocalTime().format(TIME_FORMAT);
    }

    private MobilePunch findOrThrow(Long id) {
        return mobilePunchRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("Mobile Punch", id));
    }
}
