package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.PunchOutcome;
import in.gov.jci.hrms.dto.PunchSubmission;
import in.gov.jci.hrms.entity.MobilePunch;
import in.gov.jci.hrms.entity.ReviewStatus;
import in.gov.jci.hrms.repository.MobilePunchRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.Optional;

/**
 * Runs {@link PunchIngestService#ingest} in its OWN transaction per punch, so that:
 *  - one failing event of an offline batch never rolls back (or blocks) its neighbours (partial batch failure), and
 *  - a concurrent duplicate that loses the database unique-index race (same client key, or same employee/type/instant) is converted into the stable
 *    DUPLICATE_IGNORED outcome carrying the ORIGINAL punch, instead of a 500.
 * This class is deliberately NOT transactional itself.
 */
@Service
public class PunchSubmissionService {

    private final PunchIngestService ingestService;
    private final MobilePunchRepository punchRepository;
    private final TransactionTemplate isolated;
    private final TransactionTemplate readOnly;

    public PunchSubmissionService(PunchIngestService ingestService, MobilePunchRepository punchRepository, PlatformTransactionManager txManager) {
        this.ingestService = ingestService;
        this.punchRepository = punchRepository;
        this.isolated = new TransactionTemplate(txManager);
        this.isolated.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.readOnly = new TransactionTemplate(txManager);
        this.readOnly.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.readOnly.setReadOnly(true);
    }

    public PunchOutcome submit(Long employeeId, PunchSubmission submission, boolean offline, AttendancePolicyService.Policy policy) {
        try {
            return isolated.execute(status -> ingestService.ingest(employeeId, submission, offline, policy));
        } catch (DataIntegrityViolationException race) {
            Optional<MobilePunch> winner = readOnly.execute(status -> findWinner(employeeId, submission));
            if (winner != null && winner.isPresent()) {
                return PunchOutcome.duplicate(winner.get(), "CONCURRENT_DUPLICATE");
            }
            throw race;
        }
    }

    private Optional<MobilePunch> findWinner(Long employeeId, PunchSubmission s) {
        if (s.clientUuid() != null) {
            Optional<MobilePunch> byKey = punchRepository.findByEmployeeIdAndClientUuid(employeeId, s.clientUuid());
            if (byKey.isPresent()) {
                return byKey;
            }
        }
        return punchRepository.findFirstByEmployeeIdAndPunchTypeAndReviewStatusNotAndPunchTimeBetweenOrderByPunchTimeDesc(
                employeeId, s.punchType(), ReviewStatus.REJECTED, s.punchTime(), s.punchTime().plus(Duration.ofNanos(1)));
    }
}
