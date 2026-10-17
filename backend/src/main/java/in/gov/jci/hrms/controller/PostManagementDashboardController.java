package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PostManagementDashboardResponse;
import in.gov.jci.hrms.entity.PostCreationRequestStatus;
import in.gov.jci.hrms.entity.ReconciliationRequestStatus;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.repository.PostCreationRequestRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.PostReconciliationRequestRepository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/post-management")
public class PostManagementDashboardController {

    private static final List<ReconciliationRequestStatus> PENDING_RECON_STATUSES =
            List.of(ReconciliationRequestStatus.SUBMITTED, ReconciliationRequestStatus.CLEARANCE_SUBMITTED);

    private final PostMasterRepository postMasterRepository;
    private final PostCreationRequestRepository creationRequestRepository;
    private final PostReconciliationRequestRepository reconRequestRepository;

    public PostManagementDashboardController(
            PostMasterRepository postMasterRepository,
            PostCreationRequestRepository creationRequestRepository,
            PostReconciliationRequestRepository reconRequestRepository) {
        this.postMasterRepository = postMasterRepository;
        this.creationRequestRepository = creationRequestRepository;
        this.reconRequestRepository = reconRequestRepository;
    }

    @GetMapping("/dashboard")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_VIEW')")
    public PostManagementDashboardResponse dashboard() {
        long occupied = postMasterRepository.countByVacancyStatus(VacancyStatus.OCCUPIED);
        long vacant = postMasterRepository.countByVacancyStatus(VacancyStatus.VACANT);
        long frozen = postMasterRepository.countByVacancyStatus(VacancyStatus.FROZEN);
        long abolished = postMasterRepository.countByVacancyStatus(VacancyStatus.ABOLISHED);
        long total = occupied + vacant + frozen;

        long pendingCreation = creationRequestRepository.countByStatus(PostCreationRequestStatus.PENDING_APPROVAL);

        long pendingRecon;
        try {
            pendingRecon = reconRequestRepository.countByStatusIn(PENDING_RECON_STATUSES);
        } catch (Exception e) {
            pendingRecon = 0L;
        }

        return new PostManagementDashboardResponse(total, occupied, vacant, frozen, abolished,
                pendingCreation, pendingRecon);
    }
}
