package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.EmployeeLookupPurpose;
import in.gov.jci.hrms.dto.PostLookupPurpose;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * P7 usability correction: purpose-driven eligibility, LIKE-escaping, page-size capping and the
 * minimum-length guard on the employee lookup. (The JPQL/Specification behaviour itself is proven against a real
 * database by PostManagementLookupIT.)
 */
@ExtendWith(MockitoExtension.class)
class PostManagementLookupServiceTest {

    @Mock private PostMasterRepository postMasterRepository;
    @Mock private PostIncumbencyRepository incumbencyRepository;
    @Mock private EmployeeRepository employeeRepository;

    private PostManagementLookupService service;

    @BeforeEach
    void setUp() {
        service = new PostManagementLookupService(postMasterRepository, incumbencyRepository, employeeRepository);
    }

    // ---------------------------------------------------------------- eligibility per purpose

    @Test
    void substantiveDestination_isVacantOnly() {
        assertThat(PostLookupPurpose.MOVEMENT_DESTINATION_SUBSTANTIVE.eligibleStatuses())
                .containsExactly(VacancyStatus.VACANT);
    }

    @Test
    void nonSubstantiveDestination_isVacantOrOccupied_neverFrozenAbolishedOrPending() {
        assertThat(PostLookupPurpose.MOVEMENT_DESTINATION_NON_SUBSTANTIVE.eligibleStatuses())
                .containsExactlyInAnyOrder(VacancyStatus.VACANT, VacancyStatus.OCCUPIED)
                .doesNotContain(VacancyStatus.FROZEN, VacancyStatus.ABOLISHED, VacancyStatus.APPROVED_PENDING);
    }

    @Test
    void rosterMapping_excludesFrozenAndAbolished() {
        assertThat(PostLookupPurpose.ROSTER_MAPPING.eligibleStatuses())
                .doesNotContain(VacancyStatus.FROZEN, VacancyStatus.ABOLISHED)
                .contains(VacancyStatus.VACANT, VacancyStatus.OCCUPIED);
    }

    @Test
    void authorityConfiguration_isOccupiedOnly() {
        assertThat(PostLookupPurpose.AUTHORITY_CONFIGURATION.eligibleStatuses())
                .containsExactly(VacancyStatus.OCCUPIED);
    }

    @Test
    void reconHold_identityChange_andMovementSource_excludeOnlyAbolished() {
        for (PostLookupPurpose purpose : List.of(PostLookupPurpose.RECON_HOLD, PostLookupPurpose.IDENTITY_CHANGE,
                PostLookupPurpose.MOVEMENT_SOURCE)) {
            assertThat(purpose.eligibleStatuses()).as(purpose.name())
                    .doesNotContain(VacancyStatus.ABOLISHED)
                    .contains(VacancyStatus.VACANT, VacancyStatus.OCCUPIED, VacancyStatus.FROZEN, VacancyStatus.APPROVED_PENDING);
        }
    }

    @Test
    void historyPurposes_includeEverySeat() {
        assertThat(PostLookupPurpose.HISTORY_POSTING.eligibleStatuses()).containsExactlyInAnyOrder(VacancyStatus.values());
        assertThat(PostLookupPurpose.HISTORY_ROSTER.eligibleStatuses()).containsExactlyInAnyOrder(VacancyStatus.values());
    }

    @Test
    void everyPurposeNamesAPostManagementPermission() {
        for (PostLookupPurpose purpose : PostLookupPurpose.values()) {
            assertThat(purpose.requiredPermission()).startsWith("POST_");
        }
        for (EmployeeLookupPurpose purpose : EmployeeLookupPurpose.values()) {
            assertThat(purpose.requiredPermission()).startsWith("POST_");
        }
    }

    // ---------------------------------------------------------------- post search plumbing

    @Test
    void searchPosts_passesPurposeStatuses_andEscapedLowercasePattern() {
        when(postMasterRepository.lookup(any(), any(), anyString(), anyString(), any(Pageable.class)))
                .thenReturn(Page.empty());

        service.searchPosts("  HO-IT_%  ", PostLookupPurpose.ROSTER_MAPPING, null, 0, 15);

        ArgumentCaptor<String> pattern = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> exact = ArgumentCaptor.forClass(String.class);
        verify(postMasterRepository).lookup(eq(PostLookupPurpose.ROSTER_MAPPING.eligibleStatuses()), isNull(),
                pattern.capture(), exact.capture(), any(Pageable.class));
        assertThat(pattern.getValue()).isEqualTo("%ho-it!_!%%");
        assertThat(exact.getValue()).isEqualTo("ho-it_%");
    }

    @Test
    void searchPosts_blankQuery_listsFirstPageOfEligibleSeatsOnly() {
        when(postMasterRepository.lookup(any(), any(), anyString(), anyString(), any(Pageable.class)))
                .thenReturn(Page.empty());

        service.searchPosts(null, PostLookupPurpose.MOVEMENT_DESTINATION_SUBSTANTIVE, null, 0, 15);

        verify(postMasterRepository).lookup(eq(List.of(VacancyStatus.VACANT)), isNull(), eq("%%"), eq(""), any(Pageable.class));
    }

    @Test
    void searchPosts_pageSizeIsCapped_andNegativeValuesAreClamped() {
        when(postMasterRepository.lookup(any(), any(), anyString(), anyString(), any(Pageable.class)))
                .thenReturn(Page.empty());
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);

        service.searchPosts("ho", PostLookupPurpose.HISTORY_POSTING, null, -3, 5000);

        verify(postMasterRepository).lookup(any(), any(), anyString(), anyString(), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(PostManagementLookupService.MAX_PAGE_SIZE);
        assertThat(pageable.getValue().getPageNumber()).isZero();
    }

    @Test
    void searchPosts_incumbentEmployeeFilterIsForwarded() {
        when(postMasterRepository.lookup(any(), any(), anyString(), anyString(), any(Pageable.class)))
                .thenReturn(Page.empty());

        service.searchPosts("ho", PostLookupPurpose.MOVEMENT_SOURCE, 42L, 0, 15);

        verify(postMasterRepository).lookup(any(), eq(42L), anyString(), anyString(), any(Pageable.class));
    }

    // ---------------------------------------------------------------- employee search guards

    @Test
    @SuppressWarnings("unchecked")
    void searchEmployees_shortOrBlankQuery_neverTouchesTheEmployeeTable() {
        assertThat(service.searchEmployees(null, EmployeeLookupPurpose.MOVEMENT, 0, 15).getContent()).isEmpty();
        assertThat(service.searchEmployees("", EmployeeLookupPurpose.MOVEMENT, 0, 15).getContent()).isEmpty();
        assertThat(service.searchEmployees(" a ", EmployeeLookupPurpose.MOVEMENT, 0, 15).getContent()).isEmpty();

        verifyNoInteractions(employeeRepository);
    }

    @Test
    @SuppressWarnings("unchecked")
    void searchEmployees_realQuery_usesTheNarrowSpecification_andCapsPageSize() {
        when(employeeRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);

        service.searchEmployees("2801", EmployeeLookupPurpose.LIAISON_OFFICER, 0, 999);

        verify(employeeRepository).findAll(any(Specification.class), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(PostManagementLookupService.MAX_PAGE_SIZE);
        verify(incumbencyRepository, never()).findActiveByEmployeeIds(any());
    }
}
