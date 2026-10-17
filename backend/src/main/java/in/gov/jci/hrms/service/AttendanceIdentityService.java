package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.BiometricEnrollmentMode;
import in.gov.jci.hrms.entity.BiometricReviewStatus;
import in.gov.jci.hrms.entity.DeviceApprovalStatus;
import in.gov.jci.hrms.entity.RegisteredDevice;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.RegisteredDeviceRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

/**
 * Facial-identity lifecycle and the LOCAL IDENTITY CACHE handed to a registered device for offline verification.
 *
 * Cache contract (the server stays authoritative - a cached template only lets the device pre-check a face while offline; every punch is re-verified server-side at sync):
 *  - key: (authenticated employee, APPROVED device registered to that employee, template version) -> {@code cacheVersion};
 *  - minimum data: the employee's OWN template + version + expiry; no other employee's data, no image, no employee id in the payload;
 *  - expiry: {@code IDENTITY_CACHE_TTL_HOURS} (DB policy) - after {@code expiresAt} the device must refresh or wipe;
 *  - refresh: a new template version yields a new cacheVersion; a punch/sync response carries cacheAction REFRESH / WIPE;
 *  - revocation: a REVOKED or unapproved device, a revoked template or an employee out of service is refused here and told to WIPE at the next sync;
 *  - sign-out / device reassignment: the client wipes the cache; another employee on the same device gets THEIR OWN cache only after registering and being approved.
 * This is the only endpoint that returns biometric template bytes, only to their owner, only to an approved device, with no-store caching; nothing is logged.
 *
 * {@code reviewStatus}/{@code enrollmentMode}/rejection-or-suspension reason (V238) are surfaced here for the employee's own Profile &gt; Biometric Registration page -
 * they do NOT gate this class's cache issuance, which is unchanged from before V238 (see FaceTemplateService's class javadoc).
 */
@Service
@Transactional(readOnly = true)
public class AttendanceIdentityService {

    public record FaceStatus(boolean enrolled, Integer templateVersion, BiometricReviewStatus reviewStatus, BiometricEnrollmentMode enrollmentMode,
                              String rejectedReason, String suspendedReason) {
    }

    public record IdentityCache(String cacheVersion, Instant issuedAt, Instant expiresAt, int templateVersion, String template) {
    }

    private final FaceTemplateService faceTemplateService;
    private final RegisteredDeviceRepository deviceRepository;
    private final EmployeeRepository employeeRepository;
    private final AttendancePolicyService policyService;
    private final AttendanceAuditService auditService;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public AttendanceIdentityService(FaceTemplateService faceTemplateService, RegisteredDeviceRepository deviceRepository, EmployeeRepository employeeRepository,
                                     AttendancePolicyService policyService, AttendanceAuditService auditService) {
        this(faceTemplateService, deviceRepository, employeeRepository, policyService, auditService, Clock.systemUTC());
    }

    AttendanceIdentityService(FaceTemplateService faceTemplateService, RegisteredDeviceRepository deviceRepository, EmployeeRepository employeeRepository,
                              AttendancePolicyService policyService, AttendanceAuditService auditService, Clock clock) {
        this.faceTemplateService = faceTemplateService;
        this.deviceRepository = deviceRepository;
        this.employeeRepository = employeeRepository;
        this.policyService = policyService;
        this.auditService = auditService;
        this.clock = clock;
    }

    /** Enrols the AUTHENTICATED employee's own template (the id is the principal's, never a body value). Standard mode - embedding only. */
    @Transactional
    public FaceStatus enrolOwn(Long principalEmployeeId, String templateBase64, String modelId) {
        return enrolOwn(principalEmployeeId, templateBase64, modelId, BiometricEnrollmentMode.STANDARD);
    }

    /** REMOTE mode additionally allows (does not require) a short encrypted review clip via a follow-up call - see BiometricReviewMediaService. */
    @Transactional
    public FaceStatus enrolOwn(Long principalEmployeeId, String templateBase64, String modelId, BiometricEnrollmentMode mode) {
        int version = faceTemplateService.enrol(principalEmployeeId, templateBase64, modelId, principalEmployeeId, mode);
        auditService.record("FACE_ENROLLED", principalEmployeeId, principalEmployeeId, null, "FACE_TEMPLATE", String.valueOf(version),
                "PENDING_REVIEW", "model=" + modelId + " mode=" + mode);
        return statusOwn(principalEmployeeId);
    }

    public FaceStatus statusOwn(Long principalEmployeeId) {
        Optional<FaceTemplateService.BiometricStatus> detail = faceTemplateService.statusDetail(principalEmployeeId);
        return detail.map(d -> new FaceStatus(true, d.templateVersion(), d.reviewStatus(), d.enrollmentMode(), d.rejectedReason(), d.suspendedReason()))
                .orElseGet(() -> new FaceStatus(false, null, null, null, null, null));
    }

    /** HR revocation of an enrolled template, addressed by employee CODE (never an internal id). */
    @Transactional
    public boolean revoke(String employeeCode, Long actorEmployeeId, String reason) {
        Long employeeId = employeeRepository.findByEmployeeCode(employeeCode)
                .orElseThrow(() -> new BusinessRuleViolationException("No employee with code " + employeeCode)).getId();
        boolean revoked = faceTemplateService.revoke(employeeId, actorEmployeeId, reason);
        auditService.record("FACE_REVOKED", actorEmployeeId, employeeId, null, "FACE_TEMPLATE", null, revoked ? "REVOKED" : "NOTHING_TO_REVOKE", reason);
        return revoked;
    }

    @Transactional
    public IdentityCache issueCache(Long principalEmployeeId, String deviceIdentifier) {
        RegisteredDevice device = deviceRepository.findByEmployeeIdAndDeviceIdentifier(principalEmployeeId, deviceIdentifier)
                .filter(d -> d.getStatus() == DeviceApprovalStatus.APPROVED)
                .orElseThrow(() -> new AccessDeniedException("DEVICE_NOT_APPROVED: the identity cache is issued only to an approved device registered to you"));
        byte[] template = faceTemplateService.activeTemplateBytes(principalEmployeeId)
                .orElseThrow(() -> new BusinessRuleViolationException("FACE_TEMPLATE_MISSING: no face template is enrolled - enrol first"));
        int version = faceTemplateService.activeVersion(principalEmployeeId).orElseThrow();
        Instant now = clock.instant();
        Instant expires = now.plusSeconds(3600L * policyService.current().identityCacheTtlHours());
        auditService.record("IDENTITY_CACHE_ISSUED", principalEmployeeId, principalEmployeeId, null, "REGISTERED_DEVICE", String.valueOf(device.getId()), "ISSUED", "templateVersion=" + version);
        return new IdentityCache("t" + version + "-d" + device.getId(), now, expires, version, Base64.getEncoder().encodeToString(template));
    }
}
