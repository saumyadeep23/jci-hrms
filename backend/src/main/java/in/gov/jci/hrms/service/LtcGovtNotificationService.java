package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LtcGovtNotificationRequest;
import in.gov.jci.hrms.dto.LtcGovtNotificationResponse;
import in.gov.jci.hrms.entity.LtcGovtNotification;
import in.gov.jci.hrms.entity.LtcGovtNotificationStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.LtcGovtNotificationRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * LTC-9 Government Notification Administration Service.
 *
 * <p>Maker-checker workflow for special Government LTC notifications/relaxations/extensions.
 *
 * <p>INVARIANTS enforced here:
 * <ul>
 *   <li>Special extension creates NO additional LTC entitlement (entitlement engine is authoritative).</li>
 *   <li>Original policy/block history is NEVER modified — superseded rows kept as SUPERSEDED.</li>
 *   <li>Maker (LTC_GOVT_NOTIFICATION_SUBMIT) cannot approve their own submission.</li>
 *   <li>Ordinary Rule-10 carry-forward remains automatic — admin cannot disable it here.</li>
 * </ul>
 */
@Service
public class LtcGovtNotificationService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter REF_FMT = DateTimeFormatter
            .ofPattern("yyyy/MM").withZone(IST);

    private final LtcGovtNotificationRepository repository;

    public LtcGovtNotificationService(LtcGovtNotificationRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public LtcGovtNotificationResponse submit(LtcGovtNotificationRequest req, Long submittedByUserId) {
        validateRequest(req);

        LtcGovtNotification n = new LtcGovtNotification();
        n.setNotificationNo(req.getNotificationNo());
        n.setNotificationDate(req.getNotificationDate());
        n.setTitle(req.getTitle());
        n.setIssuingAuthority(req.getIssuingAuthority());
        n.setEffectiveFrom(req.getEffectiveFrom());
        n.setEffectiveTo(req.getEffectiveTo());
        n.setApplicability(req.getApplicability());
        n.setAffectedBlockStartYear(req.getAffectedBlockStartYear());
        n.setAffectedBlockEndYear(req.getAffectedBlockEndYear());
        n.setOriginalBlockEndDate(req.getOriginalBlockEndDate());
        n.setExtendedUntilDate(req.getExtendedUntilDate());
        n.setNatureOfRelaxation(req.getNatureOfRelaxation());
        n.setDocumentRef(req.getDocumentRef());
        n.setRemarks(req.getRemarks());
        n.setSubmittedBy(submittedByUserId);
        n.setSubmittedAt(Instant.now());
        n.setStatus(LtcGovtNotificationStatus.SUBMITTED);

        n = repository.save(n);
        n.setNotificationRef(buildRef(n));
        n = repository.save(n);

        return LtcGovtNotificationResponse.from(n);
    }

    @Transactional
    public LtcGovtNotificationResponse approve(Long id, Long reviewerUserId, String remarks) {
        LtcGovtNotification n = repository.findById(id)
                .orElseThrow(() -> new BusinessRuleViolationException("Notification not found: " + id));

        if (n.getStatus() != LtcGovtNotificationStatus.SUBMITTED) {
            throw new BusinessRuleViolationException(
                    "Notification " + id + " is not in SUBMITTED status: " + n.getStatus());
        }
        if (n.getSubmittedBy().equals(reviewerUserId)) {
            throw new BusinessRuleViolationException(
                    "Maker and checker must be different users (self-approval not permitted).");
        }

        n.setStatus(LtcGovtNotificationStatus.APPROVED);
        n.setReviewedBy(reviewerUserId);
        n.setReviewedAt(Instant.now());
        n.setReviewRemarks(remarks);

        return LtcGovtNotificationResponse.from(repository.save(n));
    }

    @Transactional
    public LtcGovtNotificationResponse reject(Long id, Long reviewerUserId, String remarks) {
        LtcGovtNotification n = repository.findById(id)
                .orElseThrow(() -> new BusinessRuleViolationException("Notification not found: " + id));

        if (n.getStatus() != LtcGovtNotificationStatus.SUBMITTED) {
            throw new BusinessRuleViolationException(
                    "Notification " + id + " is not in SUBMITTED status: " + n.getStatus());
        }
        if (n.getSubmittedBy().equals(reviewerUserId)) {
            throw new BusinessRuleViolationException(
                    "Maker and checker must be different users.");
        }

        n.setStatus(LtcGovtNotificationStatus.REJECTED);
        n.setReviewedBy(reviewerUserId);
        n.setReviewedAt(Instant.now());
        n.setReviewRemarks(remarks);

        return LtcGovtNotificationResponse.from(repository.save(n));
    }

    @Transactional
    public LtcGovtNotificationResponse revoke(Long id, Long revokerUserId, String remarks) {
        LtcGovtNotification n = repository.findById(id)
                .orElseThrow(() -> new BusinessRuleViolationException("Notification not found: " + id));

        if (n.getStatus() != LtcGovtNotificationStatus.APPROVED) {
            throw new BusinessRuleViolationException(
                    "Only APPROVED notifications can be revoked. Current status: " + n.getStatus());
        }

        n.setStatus(LtcGovtNotificationStatus.REVOKED);
        n.setRevokedBy(revokerUserId);
        n.setRevokedAt(Instant.now());
        n.setRevocationRemarks(remarks);

        return LtcGovtNotificationResponse.from(repository.save(n));
    }

    /**
     * Amend an existing APPROVED notification.
     * The old notification is marked SUPERSEDED (history preserved);
     * a new SUBMITTED notification is created for checker approval.
     * No existing block entitlements are created or modified.
     */
    @Transactional
    public LtcGovtNotificationResponse amend(Long id, LtcGovtNotificationRequest req, Long submittedByUserId) {
        LtcGovtNotification old = repository.findById(id)
                .orElseThrow(() -> new BusinessRuleViolationException("Notification not found: " + id));

        if (old.getStatus() != LtcGovtNotificationStatus.APPROVED) {
            throw new BusinessRuleViolationException(
                    "Only APPROVED notifications can be amended. Current status: " + old.getStatus());
        }
        validateRequest(req);

        LtcGovtNotification amended = new LtcGovtNotification();
        amended.setNotificationNo(req.getNotificationNo());
        amended.setNotificationDate(req.getNotificationDate());
        amended.setTitle(req.getTitle());
        amended.setIssuingAuthority(req.getIssuingAuthority());
        amended.setEffectiveFrom(req.getEffectiveFrom());
        amended.setEffectiveTo(req.getEffectiveTo());
        amended.setApplicability(req.getApplicability());
        amended.setAffectedBlockStartYear(req.getAffectedBlockStartYear());
        amended.setAffectedBlockEndYear(req.getAffectedBlockEndYear());
        amended.setOriginalBlockEndDate(req.getOriginalBlockEndDate());
        amended.setExtendedUntilDate(req.getExtendedUntilDate());
        amended.setNatureOfRelaxation(req.getNatureOfRelaxation());
        amended.setDocumentRef(req.getDocumentRef());
        amended.setRemarks(req.getRemarks());
        amended.setSubmittedBy(submittedByUserId);
        amended.setSubmittedAt(Instant.now());
        amended.setStatus(LtcGovtNotificationStatus.SUBMITTED);

        amended = repository.save(amended);
        amended.setNotificationRef(buildRef(amended));
        amended = repository.save(amended);

        // Mark original as SUPERSEDED — history preserved, never deleted
        old.setStatus(LtcGovtNotificationStatus.SUPERSEDED);
        old.setSupersededBy(amended);
        repository.save(old);

        return LtcGovtNotificationResponse.from(amended);
    }

    @Transactional(readOnly = true)
    public Page<LtcGovtNotificationResponse> list(LtcGovtNotificationStatus status, Pageable pageable) {
        Page<LtcGovtNotification> page = status != null
                ? repository.findByStatusOrderByCreatedAtDesc(status, pageable)
                : repository.findAllByOrderByCreatedAtDesc(pageable);
        return page.map(LtcGovtNotificationResponse::from);
    }

    @Transactional(readOnly = true)
    public LtcGovtNotificationResponse get(Long id) {
        return LtcGovtNotificationResponse.from(
                repository.findById(id)
                        .orElseThrow(() -> new BusinessRuleViolationException("Notification not found: " + id)));
    }

    @Transactional(readOnly = true)
    public List<LtcGovtNotificationResponse> listEffective(java.time.LocalDate asOf) {
        return repository.findEffectiveApproved(asOf).stream()
                .map(LtcGovtNotificationResponse::from)
                .toList();
    }

    private String buildRef(LtcGovtNotification n) {
        String monthPart = REF_FMT.format(n.getSubmittedAt());
        return "LTC-GN/" + monthPart + "/" + String.format("%06d", n.getId());
    }

    private void validateRequest(LtcGovtNotificationRequest req) {
        if (req.getEffectiveTo() != null && req.getEffectiveTo().isBefore(req.getEffectiveFrom())) {
            throw new BusinessRuleViolationException(
                    "effective_to must not be before effective_from.");
        }
        boolean startNull = req.getAffectedBlockStartYear() == null;
        boolean endNull = req.getAffectedBlockEndYear() == null;
        if (startNull != endNull) {
            throw new BusinessRuleViolationException(
                    "affected_block_start_year and affected_block_end_year must both be set or both absent.");
        }
        if (req.getOriginalBlockEndDate() != null || req.getExtendedUntilDate() != null) {
            if (req.getOriginalBlockEndDate() == null || req.getExtendedUntilDate() == null) {
                throw new BusinessRuleViolationException(
                        "original_block_end_date and extended_until_date must both be set for an extension.");
            }
            if (!req.getExtendedUntilDate().isAfter(req.getOriginalBlockEndDate())) {
                throw new BusinessRuleViolationException(
                        "extended_until_date must be after original_block_end_date.");
            }
        }
    }
}
