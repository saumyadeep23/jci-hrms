package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.DepartmentalPurchaseCentre;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.PostAuthorityConfiguration;
import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.entity.PostIncumbency;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.exception.PostAuthorityResolutionException;
import in.gov.jci.hrms.repository.PostAuthorityConfigurationRepository;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostAuthorityResolverTest {

    @Mock private PostAuthorityConfigurationRepository configurations;
    @Mock private PostIncumbencyRepository incumbencies;

    private PostAuthorityResolver resolver;
    private final LocalDate date = LocalDate.of(2026, 9, 29);

    private Department dept;
    private RegionalOffice ro;
    private DepartmentalPurchaseCentre dpc;

    @BeforeEach
    void setUp() {
        resolver = new PostAuthorityResolver(configurations, incumbencies);
        dept = department(1L, "HR");
        ro = regionalOffice(1L, "MUM");
        dpc = dpc(1L, "DPC1");
    }

    // ---------------------------------------------------------------- HEAD_OF_ORGANISATION

    @Test
    void headOfOrganisation_resolvedViaSubstantive() {
        PostMaster post = post(10L, "HO-001");
        PostAuthorityConfiguration config = configuration(1L, post, PostAuthorityType.HEAD_OF_ORGANISATION, null, null, null, null);
        when(configurations.findEffective(PostAuthorityType.HEAD_OF_ORGANISATION, null, null, null, date))
                .thenReturn(List.of(config));
        Employee md = employee(100L, "MD1");
        when(incumbencies.findByPostIdAsOf(10L, date)).thenReturn(List.of(incumbency(post, md, AssignmentType.SUBSTANTIVE)));

        PostAuthorityResolver.Resolution r = resolver.resolve(PostAuthorityType.HEAD_OF_ORGANISATION, PostAuthorityResolver.ScopeKey.NONE, date);

        assertThat(r.isResolved()).isTrue();
        assertThat(r.holder()).isSameAs(md);
        assertThat(r.holderAssignmentType()).isEqualTo(AssignmentType.SUBSTANTIVE);
        assertThat(r.post()).isSameAs(post);
    }

    @Test
    void headOfOrganisation_noConfiguration_isVacant() {
        when(configurations.findEffective(PostAuthorityType.HEAD_OF_ORGANISATION, null, null, null, date))
                .thenReturn(List.of());

        PostAuthorityResolver.Resolution r = resolver.resolve(PostAuthorityType.HEAD_OF_ORGANISATION, PostAuthorityResolver.ScopeKey.NONE, date);

        assertThat(r.status()).isEqualTo(PostAuthorityResolver.ResolutionStatus.VACANT);
        assertThat(r.reasonCode()).isEqualTo("NO_AUTHORITY_CONFIGURED");
    }

    @Test
    void headOfOrganisation_duplicateConfiguration_isAmbiguous() {
        PostMaster p1 = post(10L, "HO-001");
        PostMaster p2 = post(11L, "HO-002");
        when(configurations.findEffective(PostAuthorityType.HEAD_OF_ORGANISATION, null, null, null, date))
                .thenReturn(List.of(
                        configuration(1L, p1, PostAuthorityType.HEAD_OF_ORGANISATION, null, null, null, null),
                        configuration(2L, p2, PostAuthorityType.HEAD_OF_ORGANISATION, null, null, null, null)));

        PostAuthorityResolver.Resolution r = resolver.resolve(PostAuthorityType.HEAD_OF_ORGANISATION, PostAuthorityResolver.ScopeKey.NONE, date);

        assertThat(r.status()).isEqualTo(PostAuthorityResolver.ResolutionStatus.AMBIGUOUS);
        assertThat(r.reasonCode()).isEqualTo("DUPLICATE_CONFIGURATION");
    }

    // ---------------------------------------------------------------- DIRECTOR

    @Test
    void director_resolvedForDepartment() {
        PostMaster post = post(20L, "DIR-001");
        when(configurations.findEffective(PostAuthorityType.DIRECTOR, 1L, null, null, date))
                .thenReturn(List.of(configuration(3L, post, PostAuthorityType.DIRECTOR, dept, null, null, null)));
        Employee director = employee(101L, "DIR1");
        when(incumbencies.findByPostIdAsOf(20L, date)).thenReturn(List.of(incumbency(post, director, AssignmentType.SUBSTANTIVE)));

        PostAuthorityResolver.Resolution r = resolver.resolve(PostAuthorityType.DIRECTOR, PostAuthorityResolver.ScopeKey.department(1L), date);

        assertThat(r.isResolved()).isTrue();
        assertThat(r.holder()).isSameAs(director);
    }

    @Test
    void director_configuredButVacantPost_isVacant() {
        PostMaster post = post(20L, "DIR-001");
        when(configurations.findEffective(PostAuthorityType.DIRECTOR, 1L, null, null, date))
                .thenReturn(List.of(configuration(3L, post, PostAuthorityType.DIRECTOR, dept, null, null, null)));
        when(incumbencies.findByPostIdAsOf(20L, date)).thenReturn(List.of());

        PostAuthorityResolver.Resolution r = resolver.resolve(PostAuthorityType.DIRECTOR, PostAuthorityResolver.ScopeKey.department(1L), date);

        assertThat(r.status()).isEqualTo(PostAuthorityResolver.ResolutionStatus.VACANT);
        assertThat(r.reasonCode()).isEqualTo("NO_ELIGIBLE_INCUMBENT");
    }

    // ---------------------------------------------------------------- HOD precedence walk

    @Test
    void hod_seniorPostVacant_fallsThroughToNextPrecedence() {
        PostMaster senior = post(30L, "HOD-SR");
        PostMaster junior = post(31L, "HOD-JR");
        PostAuthorityConfiguration seniorConfig = configuration(4L, senior, PostAuthorityType.HOD, dept, null, null, 1);
        PostAuthorityConfiguration juniorConfig = configuration(5L, junior, PostAuthorityType.HOD, dept, null, null, 2);
        when(configurations.findEffective(PostAuthorityType.HOD, 1L, null, null, date))
                .thenReturn(List.of(seniorConfig, juniorConfig));
        when(incumbencies.findByPostIdAsOf(30L, date)).thenReturn(List.of()); // senior post vacant
        Employee juniorHolder = employee(102L, "JR1");
        when(incumbencies.findByPostIdAsOf(31L, date)).thenReturn(List.of(incumbency(junior, juniorHolder, AssignmentType.SUBSTANTIVE)));

        PostAuthorityResolver.Resolution r = resolver.resolve(PostAuthorityType.HOD, PostAuthorityResolver.ScopeKey.department(1L), date);

        assertThat(r.isResolved()).isTrue();
        assertThat(r.holder()).isSameAs(juniorHolder);
        assertThat(r.post()).isSameAs(junior);
    }

    @Test
    void hod_seniorPostFilled_takesPrecedenceOverJunior() {
        PostMaster senior = post(30L, "HOD-SR");
        PostMaster junior = post(31L, "HOD-JR");
        when(configurations.findEffective(PostAuthorityType.HOD, 1L, null, null, date))
                .thenReturn(List.of(
                        configuration(4L, senior, PostAuthorityType.HOD, dept, null, null, 1),
                        configuration(5L, junior, PostAuthorityType.HOD, dept, null, null, 2)));
        Employee seniorHolder = employee(103L, "SR1");
        when(incumbencies.findByPostIdAsOf(30L, date)).thenReturn(List.of(incumbency(senior, seniorHolder, AssignmentType.SUBSTANTIVE)));

        PostAuthorityResolver.Resolution r = resolver.resolve(PostAuthorityType.HOD, PostAuthorityResolver.ScopeKey.department(1L), date);

        assertThat(r.holder()).isSameAs(seniorHolder);
        // The junior post must never even be queried once the senior post resolves.
    }

    @Test
    void hod_seniorPostAmbiguous_failsClosedWithoutTryingJunior() {
        PostMaster senior = post(30L, "HOD-SR");
        PostMaster junior = post(31L, "HOD-JR");
        when(configurations.findEffective(PostAuthorityType.HOD, 1L, null, null, date))
                .thenReturn(List.of(
                        configuration(4L, senior, PostAuthorityType.HOD, dept, null, null, 1),
                        configuration(5L, junior, PostAuthorityType.HOD, dept, null, null, 2)));
        when(incumbencies.findByPostIdAsOf(30L, date)).thenReturn(List.of(
                incumbency(senior, employee(104L, "SR2"), AssignmentType.ACTING),
                incumbency(senior, employee(105L, "SR3"), AssignmentType.ADDITIONAL_CHARGE)));

        PostAuthorityResolver.Resolution r = resolver.resolve(PostAuthorityType.HOD, PostAuthorityResolver.ScopeKey.department(1L), date);

        assertThat(r.status()).isEqualTo(PostAuthorityResolver.ResolutionStatus.AMBIGUOUS);
        assertThat(r.reasonCode()).isEqualTo("AMBIGUOUS_TEMPORARY_CHARGE");
    }

    @Test
    void hod_allConfiguredPostsVacant_isVacant() {
        PostMaster senior = post(30L, "HOD-SR");
        when(configurations.findEffective(PostAuthorityType.HOD, 1L, null, null, date))
                .thenReturn(List.of(configuration(4L, senior, PostAuthorityType.HOD, dept, null, null, 1)));
        when(incumbencies.findByPostIdAsOf(30L, date)).thenReturn(List.of());

        PostAuthorityResolver.Resolution r = resolver.resolve(PostAuthorityType.HOD, PostAuthorityResolver.ScopeKey.department(1L), date);

        assertThat(r.status()).isEqualTo(PostAuthorityResolver.ResolutionStatus.VACANT);
        assertThat(r.reasonCode()).isEqualTo("NO_ELIGIBLE_INCUMBENT");
    }

    // ---------------------------------------------------------------- REGIONAL_MANAGER

    @Test
    void regionalManager_resolvedViaSingleActingIncumbent() {
        PostMaster post = post(40L, "RM-001");
        when(configurations.findEffective(PostAuthorityType.REGIONAL_MANAGER, null, 1L, null, date))
                .thenReturn(List.of(configuration(6L, post, PostAuthorityType.REGIONAL_MANAGER, null, ro, null, null)));
        Employee acting = employee(106L, "RM1");
        when(incumbencies.findByPostIdAsOf(40L, date)).thenReturn(List.of(incumbency(post, acting, AssignmentType.ACTING)));

        PostAuthorityResolver.Resolution r = resolver.resolve(PostAuthorityType.REGIONAL_MANAGER, PostAuthorityResolver.ScopeKey.regionalOffice(1L), date);

        assertThat(r.isResolved()).isTrue();
        assertThat(r.holder()).isSameAs(acting);
        assertThat(r.holderAssignmentType()).isEqualTo(AssignmentType.ACTING);
    }

    @Test
    void regionalManager_multipleSubstantive_isAmbiguousDuplicate() {
        PostMaster post = post(40L, "RM-001");
        when(configurations.findEffective(PostAuthorityType.REGIONAL_MANAGER, null, 1L, null, date))
                .thenReturn(List.of(configuration(6L, post, PostAuthorityType.REGIONAL_MANAGER, null, ro, null, null)));
        when(incumbencies.findByPostIdAsOf(40L, date)).thenReturn(List.of(
                incumbency(post, employee(107L, "RM2"), AssignmentType.SUBSTANTIVE),
                incumbency(post, employee(108L, "RM3"), AssignmentType.SUBSTANTIVE)));

        PostAuthorityResolver.Resolution r = resolver.resolve(PostAuthorityType.REGIONAL_MANAGER, PostAuthorityResolver.ScopeKey.regionalOffice(1L), date);

        assertThat(r.status()).isEqualTo(PostAuthorityResolver.ResolutionStatus.AMBIGUOUS);
        assertThat(r.reasonCode()).isEqualTo("DUPLICATE_SUBSTANTIVE_INCUMBENT");
    }

    @Test
    void regionalManager_multipleTemporaryCharges_isAmbiguous() {
        PostMaster post = post(40L, "RM-001");
        when(configurations.findEffective(PostAuthorityType.REGIONAL_MANAGER, null, 1L, null, date))
                .thenReturn(List.of(configuration(6L, post, PostAuthorityType.REGIONAL_MANAGER, null, ro, null, null)));
        when(incumbencies.findByPostIdAsOf(40L, date)).thenReturn(List.of(
                incumbency(post, employee(109L, "RM4"), AssignmentType.ACTING),
                incumbency(post, employee(110L, "RM5"), AssignmentType.ADDITIONAL_CHARGE)));

        PostAuthorityResolver.Resolution r = resolver.resolve(PostAuthorityType.REGIONAL_MANAGER, PostAuthorityResolver.ScopeKey.regionalOffice(1L), date);

        assertThat(r.status()).isEqualTo(PostAuthorityResolver.ResolutionStatus.AMBIGUOUS);
        assertThat(r.reasonCode()).isEqualTo("AMBIGUOUS_TEMPORARY_CHARGE");
    }

    @Test
    void regionalManager_substantivePreferredOverConcurrentTemporaryCharge() {
        PostMaster post = post(40L, "RM-001");
        when(configurations.findEffective(PostAuthorityType.REGIONAL_MANAGER, null, 1L, null, date))
                .thenReturn(List.of(configuration(6L, post, PostAuthorityType.REGIONAL_MANAGER, null, ro, null, null)));
        Employee substantive = employee(111L, "RM6");
        when(incumbencies.findByPostIdAsOf(40L, date)).thenReturn(List.of(
                incumbency(post, substantive, AssignmentType.SUBSTANTIVE),
                incumbency(post, employee(112L, "RM7"), AssignmentType.ACTING)));

        PostAuthorityResolver.Resolution r = resolver.resolve(PostAuthorityType.REGIONAL_MANAGER, PostAuthorityResolver.ScopeKey.regionalOffice(1L), date);

        assertThat(r.holder()).isSameAs(substantive);
        assertThat(r.holderAssignmentType()).isEqualTo(AssignmentType.SUBSTANTIVE);
    }

    @Test
    void regionalManager_inactiveEmployeeExcluded_fallsBackToVacant() {
        PostMaster post = post(40L, "RM-001");
        when(configurations.findEffective(PostAuthorityType.REGIONAL_MANAGER, null, 1L, null, date))
                .thenReturn(List.of(configuration(6L, post, PostAuthorityType.REGIONAL_MANAGER, null, ro, null, null)));
        Employee resigned = employee(113L, "RM8");
        ReflectionTestUtils.setField(resigned, "status", EmployeeStatus.RESIGNED);
        when(incumbencies.findByPostIdAsOf(40L, date)).thenReturn(List.of(incumbency(post, resigned, AssignmentType.SUBSTANTIVE)));

        PostAuthorityResolver.Resolution r = resolver.resolve(PostAuthorityType.REGIONAL_MANAGER, PostAuthorityResolver.ScopeKey.regionalOffice(1L), date);

        assertThat(r.status()).isEqualTo(PostAuthorityResolver.ResolutionStatus.VACANT);
    }

    // ---------------------------------------------------------------- DPC_MANAGER

    @Test
    void dpcManager_noConfiguration_isVacant() {
        when(configurations.findEffective(PostAuthorityType.DPC_MANAGER, null, null, 1L, date)).thenReturn(List.of());

        PostAuthorityResolver.Resolution r = resolver.resolve(PostAuthorityType.DPC_MANAGER, PostAuthorityResolver.ScopeKey.dpc(1L), date);

        assertThat(r.status()).isEqualTo(PostAuthorityResolver.ResolutionStatus.VACANT);
        assertThat(r.reasonCode()).isEqualTo("NO_AUTHORITY_CONFIGURED");
    }

    @Test
    void dpcManager_resolved() {
        PostMaster post = post(50L, "DPCM-001");
        when(configurations.findEffective(PostAuthorityType.DPC_MANAGER, null, null, 1L, date))
                .thenReturn(List.of(configuration(7L, post, PostAuthorityType.DPC_MANAGER, null, null, dpc, null)));
        Employee holder = employee(114L, "DP1");
        when(incumbencies.findByPostIdAsOf(50L, date)).thenReturn(List.of(incumbency(post, holder, AssignmentType.SUBSTANTIVE)));

        PostAuthorityResolver.Resolution r = resolver.resolve(PostAuthorityType.DPC_MANAGER, PostAuthorityResolver.ScopeKey.dpc(1L), date);

        assertThat(r.holder()).isSameAs(holder);
    }

    // ---------------------------------------------------------------- resolveOrThrow

    @Test
    void resolveOrThrow_vacant_throwsDomainException() {
        when(configurations.findEffective(eq(PostAuthorityType.DPC_MANAGER), isNull(), isNull(), eq(1L), any()))
                .thenReturn(List.of());

        assertThatThrownBy(() -> resolver.resolveOrThrow(PostAuthorityType.DPC_MANAGER, PostAuthorityResolver.ScopeKey.dpc(1L), date))
                .isInstanceOf(PostAuthorityResolutionException.class)
                .extracting(ex -> ((PostAuthorityResolutionException) ex).getReasonCode())
                .isEqualTo("NO_AUTHORITY_CONFIGURED");
    }

    @Test
    void resolveOrThrow_resolved_returnsResolution() {
        PostMaster post = post(50L, "DPCM-001");
        when(configurations.findEffective(PostAuthorityType.DPC_MANAGER, null, null, 1L, date))
                .thenReturn(List.of(configuration(7L, post, PostAuthorityType.DPC_MANAGER, null, null, dpc, null)));
        Employee holder = employee(115L, "DP2");
        when(incumbencies.findByPostIdAsOf(50L, date)).thenReturn(List.of(incumbency(post, holder, AssignmentType.SUBSTANTIVE)));

        PostAuthorityResolver.Resolution r = resolver.resolveOrThrow(PostAuthorityType.DPC_MANAGER, PostAuthorityResolver.ScopeKey.dpc(1L), date);

        assertThat(r.holder()).isSameAs(holder);
    }

    // ---------------------------------------------------------------- LOOK_AFTER exclusion

    @Test
    void lookAfterIncumbent_isNeverEligible_resolvesAsVacantEvenAlone() {
        PostMaster post = post(60L, "LA-001");
        when(configurations.findEffective(PostAuthorityType.DPC_MANAGER, null, null, 1L, date))
                .thenReturn(List.of(configuration(8L, post, PostAuthorityType.DPC_MANAGER, null, null, dpc, null)));
        when(incumbencies.findByPostIdAsOf(60L, date)).thenReturn(List.of(
                incumbency(post, employee(116L, "LA1"), AssignmentType.LOOK_AFTER)));

        PostAuthorityResolver.Resolution r = resolver.resolve(PostAuthorityType.DPC_MANAGER, PostAuthorityResolver.ScopeKey.dpc(1L), date);

        assertThat(r.status()).isEqualTo(PostAuthorityResolver.ResolutionStatus.VACANT);
        assertThat(r.reasonCode()).isEqualTo("NO_ELIGIBLE_INCUMBENT");
    }

    @Test
    void lookAfterIncumbent_neverBreaksTheAmbiguityCheck_substantiveStillResolvesAlone() {
        PostMaster post = post(61L, "LA-002");
        when(configurations.findEffective(PostAuthorityType.DPC_MANAGER, null, null, 1L, date))
                .thenReturn(List.of(configuration(9L, post, PostAuthorityType.DPC_MANAGER, null, null, dpc, null)));
        Employee substantive = employee(117L, "LA2");
        when(incumbencies.findByPostIdAsOf(61L, date)).thenReturn(List.of(
                incumbency(post, substantive, AssignmentType.SUBSTANTIVE),
                incumbency(post, employee(118L, "LA3"), AssignmentType.LOOK_AFTER)));

        PostAuthorityResolver.Resolution r = resolver.resolve(PostAuthorityType.DPC_MANAGER, PostAuthorityResolver.ScopeKey.dpc(1L), date);

        assertThat(r.holder()).isSameAs(substantive);
    }

    // ---------------------------------------------------------------- multi-scope holding

    @Test
    void oneEmployee_canResolveAsAuthorityForMultipleScopesViaSeparatePostIncumbencies() {
        // The same employee substantively holds the Director post for department 1 and the
        // Regional Manager post for region 1 - two distinct post_incumbency rows, no special-casing.
        PostMaster directorPost = post(70L, "DIR-MULTI");
        PostMaster rmPost = post(71L, "RM-MULTI");
        Employee multiRoleHolder = employee(119L, "MULTI1");

        when(configurations.findEffective(PostAuthorityType.DIRECTOR, 1L, null, null, date))
                .thenReturn(List.of(configuration(10L, directorPost, PostAuthorityType.DIRECTOR, dept, null, null, null)));
        when(incumbencies.findByPostIdAsOf(70L, date)).thenReturn(List.of(incumbency(directorPost, multiRoleHolder, AssignmentType.SUBSTANTIVE)));

        when(configurations.findEffective(PostAuthorityType.REGIONAL_MANAGER, null, 1L, null, date))
                .thenReturn(List.of(configuration(11L, rmPost, PostAuthorityType.REGIONAL_MANAGER, null, ro, null, null)));
        when(incumbencies.findByPostIdAsOf(71L, date)).thenReturn(List.of(incumbency(rmPost, multiRoleHolder, AssignmentType.SUBSTANTIVE)));

        PostAuthorityResolver.Resolution directorResolution =
                resolver.resolve(PostAuthorityType.DIRECTOR, PostAuthorityResolver.ScopeKey.department(1L), date);
        PostAuthorityResolver.Resolution rmResolution =
                resolver.resolve(PostAuthorityType.REGIONAL_MANAGER, PostAuthorityResolver.ScopeKey.regionalOffice(1L), date);

        assertThat(directorResolution.holder()).isSameAs(multiRoleHolder);
        assertThat(rmResolution.holder()).isSameAs(multiRoleHolder);
        assertThat(directorResolution.post()).isNotEqualTo(rmResolution.post());
    }

    // ---------------------------------------------------------------- caller-shape validation

    @Test
    void hodWithoutDepartmentScope_rejectedAsCallerError() {
        assertThatThrownBy(() -> resolver.resolve(PostAuthorityType.HOD, PostAuthorityResolver.ScopeKey.NONE, date))
                .isInstanceOf(MasterDataValidationException.class);
    }

    @Test
    void headOfOrganisationWithScope_rejectedAsCallerError() {
        assertThatThrownBy(() -> resolver.resolve(PostAuthorityType.HEAD_OF_ORGANISATION, PostAuthorityResolver.ScopeKey.department(1L), date))
                .isInstanceOf(MasterDataValidationException.class);
    }

    // ---------------------------------------------------------------- helpers

    private Department department(long id, String code) {
        Department d = new Department(code, code + " Department");
        ReflectionTestUtils.setField(d, "id", id);
        return d;
    }

    private RegionalOffice regionalOffice(long id, String code) {
        RegionalOffice o = new RegionalOffice(code, code + " Office", "MH", in.gov.jci.hrms.entity.CityClass.X, true);
        ReflectionTestUtils.setField(o, "id", id);
        return o;
    }

    private DepartmentalPurchaseCentre dpc(long id, String code) {
        DepartmentalPurchaseCentre d = new DepartmentalPurchaseCentre(
                regionalOffice(99L, "PARENT"), code, code + " DPC", "District", "State", true);
        ReflectionTestUtils.setField(d, "id", id);
        return d;
    }

    private Employee employee(long id, String code) {
        Designation d = new Designation("Officer " + code);
        Employee e = new Employee(code, "First", "Last", code + "@x.test", LocalDate.of(2020, 1, 1), dept, d);
        ReflectionTestUtils.setField(e, "id", id);
        return e;
    }

    private PostMaster post(long id, String code) {
        Designation d = new Designation("Post Designation " + code);
        PostMaster p = new PostMaster(code, code, dept, d, true);
        ReflectionTestUtils.setField(p, "id", id);
        return p;
    }

    private PostIncumbency incumbency(PostMaster post, Employee employee, AssignmentType type) {
        return new PostIncumbency(post, employee, type, LocalDate.of(2020, 1, 1));
    }

    private PostAuthorityConfiguration configuration(long id, PostMaster post, PostAuthorityType type,
                                                       Department department, RegionalOffice regionalOffice,
                                                       DepartmentalPurchaseCentre dpc, Integer hodPrecedence) {
        PostAuthorityConfiguration c = new PostAuthorityConfiguration(post, type, department, regionalOffice, dpc,
                hodPrecedence, LocalDate.of(2026, 1, 1), "ORDER/1", null, null, "checker@jci");
        ReflectionTestUtils.setField(c, "id", id);
        return c;
    }
}
