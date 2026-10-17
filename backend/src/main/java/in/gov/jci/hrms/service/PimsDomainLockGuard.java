package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.PimsVerificationDomain;
import in.gov.jci.hrms.entity.PimsVerificationState;
import in.gov.jci.hrms.exception.VerifiedDomainLockedException;
import in.gov.jci.hrms.repository.PimsDomainVerificationRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Protects VERIFIED_LOCKED baselines from ordinary generic edits. Called by the generic (direct CRUD) controllers only;
 * governed change-request approvals and specialised workflows are the authorised routes that intentionally bypass it.
 * There is no unlock path - an exceptional-correction process is a separate, unapproved business process (BCR).
 */
@Component
public class PimsDomainLockGuard {

    private final PimsDomainVerificationRepository verifications;

    public PimsDomainLockGuard(PimsDomainVerificationRepository verifications) {
        this.verifications = verifications;
    }

    @Transactional(readOnly = true)
    public void assertGenericEditAllowed(Long employeeId, PimsVerificationDomain domain) {
        if (employeeId != null && verifications.existsByEmployee_IdAndDomainAndState(employeeId, domain, PimsVerificationState.VERIFIED_LOCKED)) {
            throw new VerifiedDomainLockedException("The " + domain.label() + " baseline of this employee is verified and permanently locked. "
                    + "Use the governed change route for this data (change request, specialised workflow, or report a discrepancy).");
        }
    }
}
