package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.SanctionedStrengthRequestDto;
import in.gov.jci.hrms.dto.SanctionedStrengthRequestResponse;
import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.SanctionedGroupRequestStatus;
import in.gov.jci.hrms.entity.SanctionedGroupRequestType;
import in.gov.jci.hrms.entity.SanctionedGroupStatus;
import in.gov.jci.hrms.entity.SanctionedScaleGroup;
import in.gov.jci.hrms.entity.SanctionedScaleGroupRequest;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DepartmentalPurchaseCentreRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import in.gov.jci.hrms.repository.SanctionedScaleGroupRepository;
import in.gov.jci.hrms.repository.SanctionedScaleGroupRequestRepository;
import in.gov.jci.hrms.repository.SanctionedScaleGroupAsOfRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SanctionedStrengthServiceTest {

    @Mock SanctionedScaleGroupRepository groupRepository;
    @Mock SanctionedScaleGroupRequestRepository requestRepository;
    @Mock SanctionedScaleGroupAsOfRepository asOfRepository;
    @Mock DepartmentRepository departmentRepository;
    @Mock RegionalOfficeRepository roRepository;
    @Mock DepartmentalPurchaseCentreRepository dpcRepository;
    @Mock GradeScaleMasterRepository gradeScaleRepository;
    @Mock DesignationRepository designationRepository;

    @InjectMocks SanctionedStrengthService service;

    private SanctionedStrengthRequestDto createGroupDto(String groupCode, int sanctionedNum) {
        return new SanctionedStrengthRequestDto(
                SanctionedGroupRequestType.CREATE_GROUP,
                groupCode,
                "HR Executive Group",
                Cadre.EXECUTIVE,
                null, null, null,
                sanctionedNum,
                LocalDate.of(2026, 4, 1),
                "ORDER/2026/001",
                "Test group",
                List.of(),
                List.of(),
                null
        );
    }

    private SanctionedScaleGroupRequest submittedRequest(SanctionedGroupRequestType type) {
        SanctionedScaleGroupRequest r = new SanctionedScaleGroupRequest("SSRQ-2026-000001", type, null);
        r.setSubmittedBy("hr_maker");
        r.setProposedGroupCode("SSG-001");
        r.setProposedTitle("Test Group");
        r.setProposedCadre(Cadre.EXECUTIVE);
        r.setProposedSanctionedNumber(10);
        r.setProposedEffectiveFrom(LocalDate.of(2026, 4, 1));
        r.setProposedSourceReference("ORDER/001");
        return r;
    }

    @Test
    void submit_createGroup_returnsRequestWithSubmittedStatus() {
        when(groupRepository.existsByGroupCode("SSG-001")).thenReturn(false);
        when(requestRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        SanctionedStrengthRequestResponse resp = service.submit(createGroupDto("SSG-001", 5), "hr_maker");

        assertThat(resp.status()).isEqualTo(SanctionedGroupRequestStatus.SUBMITTED);
        assertThat(resp.requestType()).isEqualTo(SanctionedGroupRequestType.CREATE_GROUP);
    }

    @Test
    void submit_duplicateGroupCode_throwsConflict() {
        when(groupRepository.existsByGroupCode("SSG-DUP")).thenReturn(true);

        assertThatThrownBy(() -> service.submit(createGroupDto("SSG-DUP", 5), "hr_maker"))
                .isInstanceOf(MasterDataConflictException.class)
                .hasMessageContaining("SSG-DUP");
    }

    @Test
    void submit_negativeSanctionedNumber_throwsValidation() {
        assertThatThrownBy(() -> service.submit(createGroupDto("SSG-NEG", -1), "hr_maker"))
                .isInstanceOf(MasterDataValidationException.class);
    }

    @Test
    void submit_zeroSanctionedNumber_isAllowed() {
        when(groupRepository.existsByGroupCode("SSG-ZERO")).thenReturn(false);
        when(requestRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        SanctionedStrengthRequestResponse resp = service.submit(createGroupDto("SSG-ZERO", 0), "hr_maker");
        assertThat(resp.proposedSanctionedNumber()).isEqualTo(0);
    }

    @Test
    void submit_multipleScopes_throwsValidation() {
        SanctionedStrengthRequestDto dto = new SanctionedStrengthRequestDto(
                SanctionedGroupRequestType.CREATE_GROUP,
                "SSG-X", "Title", Cadre.EXECUTIVE,
                1L, 2L, null,
                5, LocalDate.now(), "REF", null,
                List.of(), List.of(), null);
        assertThatThrownBy(() -> service.submit(dto, "hr_maker"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("scope");
    }

    @Test
    void submit_amendGroup_missingTargetGroupId_throwsValidation() {
        SanctionedStrengthRequestDto dto = new SanctionedStrengthRequestDto(
                SanctionedGroupRequestType.AMEND_GROUP,
                null, "Updated Title", Cadre.EXECUTIVE,
                null, null, null,
                8, LocalDate.now(), "REF2", null,
                List.of(), List.of(), null);
        assertThatThrownBy(() -> service.submit(dto, "hr_maker"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("targetGroupId");
    }

    @Test
    void submit_amendGroup_activePendingRequest_throwsConflict() {
        SanctionedScaleGroup existingGroup = new SanctionedScaleGroup(
                "SSG-BUSY", "Busy Group", Cadre.EXECUTIVE, null, null, null,
                10, LocalDate.now(), "REF", null);

        when(groupRepository.findById(1L)).thenReturn(Optional.of(existingGroup));
        when(requestRepository.existsByTargetGroup_IdAndStatus(
                existingGroup.getId(), SanctionedGroupRequestStatus.SUBMITTED)).thenReturn(true);

        SanctionedStrengthRequestDto dto = new SanctionedStrengthRequestDto(
                SanctionedGroupRequestType.AMEND_GROUP,
                null, "Updated Title", null, null, null, null,
                8, LocalDate.now(), "REF2", null,
                List.of(), List.of(), 1L);

        assertThatThrownBy(() -> service.submit(dto, "hr_maker"))
                .isInstanceOf(MasterDataConflictException.class);
    }

    @Test
    void approve_createGroup_createsLiveGroup() {
        SanctionedScaleGroupRequest request = submittedRequest(SanctionedGroupRequestType.CREATE_GROUP);
        when(requestRepository.findById(1L)).thenReturn(Optional.of(request));
        when(groupRepository.existsByGroupCode("SSG-001")).thenReturn(false);
        when(groupRepository.save(any())).thenAnswer(inv -> {
            SanctionedScaleGroup group = inv.getArgument(0);
            ReflectionTestUtils.setField(group, "id", 99L);
            return group;
        });
        when(asOfRepository.findByGroup_IdOrderByEffectiveStartDateDesc(99L)).thenReturn(List.of());

        SanctionedStrengthRequestResponse resp = service.approve(1L, 0L, "LGTM", "hr_checker");
        assertThat(resp.status()).isEqualTo(SanctionedGroupRequestStatus.APPROVED);
    }

    @Test
    void approve_selfApproval_throwsBusinessRule() {
        SanctionedScaleGroupRequest request = submittedRequest(SanctionedGroupRequestType.CREATE_GROUP);
        when(requestRepository.findById(1L)).thenReturn(Optional.of(request));

        assertThatThrownBy(() -> service.approve(1L, 0L, "Self", "hr_maker"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Self-approval");
    }

    @Test
    void approve_alreadyApproved_throwsBusinessRule() {
        SanctionedScaleGroupRequest request = submittedRequest(SanctionedGroupRequestType.CREATE_GROUP);
        request.setStatus(SanctionedGroupRequestStatus.APPROVED);
        when(requestRepository.findById(1L)).thenReturn(Optional.of(request));

        assertThatThrownBy(() -> service.approve(1L, 0L, "", "hr_checker"))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void reject_movesToRejectedStatus() {
        SanctionedScaleGroupRequest request = submittedRequest(SanctionedGroupRequestType.CREATE_GROUP);
        when(requestRepository.findById(2L)).thenReturn(Optional.of(request));

        SanctionedStrengthRequestResponse resp = service.reject(2L, 0L, "Not approved", "hr_checker");
        assertThat(resp.status()).isEqualTo(SanctionedGroupRequestStatus.REJECTED);
    }

    @Test
    void withdraw_bySubmitter_movesToWithdrawn() {
        SanctionedScaleGroupRequest request = submittedRequest(SanctionedGroupRequestType.CREATE_GROUP);
        when(requestRepository.findById(3L)).thenReturn(Optional.of(request));

        SanctionedStrengthRequestResponse resp = service.withdraw(3L, "hr_maker");
        assertThat(resp.status()).isEqualTo(SanctionedGroupRequestStatus.WITHDRAWN);
    }

    @Test
    void withdraw_byOtherUser_throwsBusinessRule() {
        SanctionedScaleGroupRequest request = submittedRequest(SanctionedGroupRequestType.CREATE_GROUP);
        when(requestRepository.findById(4L)).thenReturn(Optional.of(request));

        assertThatThrownBy(() -> service.withdraw(4L, "other_user"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("submitter");
    }

    @Test
    void getGroupById_notFound_throwsMasterDataNotFoundException() {
        when(groupRepository.findById(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getGroupById(99L))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    @Test
    void getRequestById_notFound_throwsMasterDataNotFoundException() {
        when(requestRepository.findById(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getRequestById(99L))
                .isInstanceOf(MasterDataNotFoundException.class);
    }
}
