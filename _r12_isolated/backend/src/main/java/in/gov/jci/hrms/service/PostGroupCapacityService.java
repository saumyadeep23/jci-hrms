package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.PostGroupAssignmentResponse;
import in.gov.jci.hrms.dto.PostGroupCapacityResponse;
import in.gov.jci.hrms.dto.PostGroupUnmappedPostResponse;
import in.gov.jci.hrms.entity.PostScaleGroupAssignment;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.PostScaleGroupAssignmentRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.SanctionedScaleGroupRepository;
import in.gov.jci.hrms.repository.SanctionedScaleGroupAsOfRepository;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class PostGroupCapacityService {

    private final PostScaleGroupAssignmentRepository assignmentRepository;
    private final SanctionedScaleGroupRepository groupRepository;
    private final SanctionedScaleGroupAsOfRepository sanctionedAsOfRepository;
    private final PostMasterRepository postMasterRepository;

    public PostGroupCapacityService(PostScaleGroupAssignmentRepository assignmentRepository,
                                    SanctionedScaleGroupRepository groupRepository,
                                    SanctionedScaleGroupAsOfRepository sanctionedAsOfRepository,
                                    PostMasterRepository postMasterRepository) {
        this.assignmentRepository = assignmentRepository;
        this.groupRepository = groupRepository;
        this.sanctionedAsOfRepository = sanctionedAsOfRepository;
        this.postMasterRepository = postMasterRepository;
    }

    public PostGroupCapacityResponse getCapacity(Long groupId, LocalDate onDate) {
        LocalDate asOf = onDate != null ? onDate : LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
        var group = groupRepository.findById(groupId)
                .orElseThrow(() -> new MasterDataNotFoundException("SanctionedScaleGroup", groupId));

        List<PostScaleGroupAssignment> assignments = assignmentRepository.findCurrentForGroup(groupId, asOf);
        int sanctionedCount = sanctionedAsOfRepository.findEffective(groupId, asOf)
                .map(s -> s.getSanctionedCount())
                .orElse(group.getSanctionedNumber());

        long seatsActive = assignments.stream()
                .filter(a -> a.getPost() != null && a.getPost().isActive())
                .count();
        long seatsOccupied = assignments.stream()
                .filter(a -> a.getPost() != null && a.getPost().isActive()
                        && VacancyStatus.OCCUPIED.equals(a.getPost().getVacancyStatus()))
                .count();
        long seatsVacant = seatsActive - seatsOccupied;
        long capacityRemaining = Math.max(0L, sanctionedCount - seatsActive);
        boolean capacityBreach = seatsActive > sanctionedCount;

        return new PostGroupCapacityResponse(
                group.getId(), group.getGroupCode(), group.getTitle(), group.getCadre().name(),
                asOf, sanctionedCount,
                seatsActive, seatsOccupied, seatsVacant, assignmentRepository.countActiveUnmappedOn(asOf),
                capacityRemaining, capacityBreach);
    }

    public List<PostGroupAssignmentResponse> getAssignmentHistory(Long postId) {
        return assignmentRepository.findByPost_IdOrderByEffectiveDateDesc(postId).stream()
                .map(PostGroupAssignmentResponse::from)
                .toList();
    }

    public Page<PostGroupUnmappedPostResponse> getUnmappedPosts(LocalDate onDate, Pageable pageable) {
        LocalDate asOf = onDate != null ? onDate : LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
        return postMasterRepository.findActiveUnmappedOn(asOf, pageable)
                .map(PostGroupUnmappedPostResponse::from);
    }

}
