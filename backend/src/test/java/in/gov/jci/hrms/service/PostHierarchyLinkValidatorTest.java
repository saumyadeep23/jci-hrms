package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.PostAuthorityConfiguration;
import in.gov.jci.hrms.entity.PostAuthorityType;
import org.mockito.Mockito;
import in.gov.jci.hrms.entity.PostCreationRequestType;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.repository.PostAuthorityConfigurationRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostHierarchyLinkValidatorTest {

    @Mock private PostMasterRepository postMasterRepository;
    @Mock private PostAuthorityConfigurationRepository authorityConfigRepository;

    private PostHierarchyLinkValidator validator;

    @BeforeEach
    void setUp() {
        validator = new PostHierarchyLinkValidator(postMasterRepository, authorityConfigRepository);
    }

    // ---------------------------------------------------------------- validate (submit-time)

    @Test
    void validate_createPost_selfReferenceIgnored_noException() {
        PostMaster op = post(99L, "P-99");
        // For CREATE_POST targetPost is null — self-reference check is skipped
        assertThatCode(() -> validator.validate(PostCreationRequestType.CREATE_POST, null, op, null, null))
                .doesNotThrowAnyException();
    }

    @Test
    void validate_identityChange_opSelfReference_throws() {
        PostMaster target = post(5L, "P-05");
        // op references the same post being changed
        assertThatThrownBy(() -> validator.validate(
                PostCreationRequestType.IDENTITY_CHANGE, target, target, null, null))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("operational_reporting_post_id")
                .hasMessageContaining("self-reference");
    }

    @Test
    void validate_identityChange_adminSelfReference_throws() {
        PostMaster target = post(5L, "P-05");
        PostMaster op = post(10L, "P-10");
        assertThatThrownBy(() -> validator.validate(
                PostCreationRequestType.IDENTITY_CHANGE, target, op, target, null))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("administrative_reporting_post_id");
    }

    @Test
    void validate_identityChange_acceptSelfReference_throws() {
        PostMaster target = post(5L, "P-05");
        PostMaster op = post(10L, "P-10");
        assertThatThrownBy(() -> validator.validate(
                PostCreationRequestType.IDENTITY_CHANGE, target, op, null, target))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("accepting_authority_post_id");
    }

    @Test
    void validate_identityChange_noSelfReference_noException() {
        PostMaster target = post(5L, "P-05");
        PostMaster op = post(10L, "P-10");
        PostMaster admin = post(20L, "P-20");
        PostMaster accept = post(30L, "P-30");
        assertThatCode(() -> validator.validate(
                PostCreationRequestType.IDENTITY_CHANGE, target, op, admin, accept))
                .doesNotThrowAnyException();
    }

    // ---------------------------------------------------------------- validateAtApproval – cycle detection

    @Test
    void validateAtApproval_directCycle_throws() {
        // Post A (subjectPostId=5) sets opPost=B; B's operational_reporting_post chains back to A
        PostMaster postA = post(5L, "P-05");
        PostMaster postB = post(10L, "P-10");
        postB.setOperationalReportingPost(postA); // B → A (creates cycle: 5→10→5)

        // opPost is not null so HoO check is skipped
        assertThatThrownBy(() -> validator.validateAtApproval(5L, postB, null, null))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("cycle");
    }

    @Test
    void validateAtApproval_noCycle_noException() {
        // Post A (subjectPostId=5) sets opPost=B; B has no further link
        PostMaster postB = post(10L, "P-10");
        postB.setOperationalReportingPost(null); // B is the terminal

        // opPost is non-null so HoO terminal check is skipped; no cycle back to 5
        assertThatCode(() -> validator.validateAtApproval(5L, postB, null, null))
                .doesNotThrowAnyException();
    }

    @Test
    void validateAtApproval_createPost_noCycle_noException() {
        PostMaster postB = post(10L, "P-10");
        postB.setOperationalReportingPost(null);

        // For CREATE_POST subjectPostId is null — no cycle detection possible;
        // opPost is non-null so HoO terminal check is also skipped
        assertThatCode(() -> validator.validateAtApproval(null, postB, null, null))
                .doesNotThrowAnyException();
    }

    // ---------------------------------------------------------------- validateAtApproval – HoO terminal rule

    @Test
    void validateAtApproval_identityChange_removeOpPost_postIsHoO_noException() {
        PostMaster hoO = post(1L, "P-HoO");
        PostAuthorityConfiguration config = Mockito.mock(PostAuthorityConfiguration.class);

        when(authorityConfigRepository.findByPost_IdAndAuthorityTypeAndEffectiveToIsNullAndDeletedAtIsNull(
                1L, PostAuthorityType.HEAD_OF_ORGANISATION))
                .thenReturn(List.of(config));

        // opPost is null — HoO terminal check kicks in; post IS the HoO → allowed
        assertThatCode(() -> validator.validateAtApproval(1L, null, null, null))
                .doesNotThrowAnyException();
    }

    @Test
    void validateAtApproval_identityChange_removeOpPost_postIsNotHoO_throws() {
        PostMaster regularPost = post(5L, "P-05");

        when(authorityConfigRepository.findByPost_IdAndAuthorityTypeAndEffectiveToIsNullAndDeletedAtIsNull(
                5L, PostAuthorityType.HEAD_OF_ORGANISATION))
                .thenReturn(List.of()); // not the HoO

        assertThatThrownBy(() -> validator.validateAtApproval(5L, null, null, null))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("HEAD_OF_ORGANISATION");
    }

    @Test
    void validateAtApproval_createPost_nullOpPost_noHoOExists_allowed() {
        // Bootstrap scenario: no HoO configured yet, first post may be the HoO terminal
        when(authorityConfigRepository.findEffective(
                eq(PostAuthorityType.HEAD_OF_ORGANISATION), isNull(), isNull(), isNull(), any(LocalDate.class)))
                .thenReturn(List.of()); // no HoO configured

        assertThatCode(() -> validator.validateAtApproval(null, null, null, null))
                .doesNotThrowAnyException();
    }

    @Test
    void validateAtApproval_createPost_nullOpPost_hoOAlreadyExists_throws() {
        PostAuthorityConfiguration existingHoO = Mockito.mock(PostAuthorityConfiguration.class);

        when(authorityConfigRepository.findEffective(
                eq(PostAuthorityType.HEAD_OF_ORGANISATION), isNull(), isNull(), isNull(), any(LocalDate.class)))
                .thenReturn(List.of(existingHoO)); // HoO already configured

        assertThatThrownBy(() -> validator.validateAtApproval(null, null, null, null))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("HEAD_OF_ORGANISATION");
    }

    // ---------------------------------------------------------------- validateAtApproval – HoO may not have parents

    @Test
    void validateAtApproval_identityChange_hoO_withOpPost_throws() {
        PostAuthorityConfiguration config = Mockito.mock(PostAuthorityConfiguration.class);
        when(authorityConfigRepository.findByPost_IdAndAuthorityTypeAndEffectiveToIsNullAndDeletedAtIsNull(
                1L, PostAuthorityType.HEAD_OF_ORGANISATION))
                .thenReturn(List.of(config));

        PostMaster somePost = post(10L, "P-10");
        // HoO post cannot have an operational reporting parent
        assertThatThrownBy(() -> validator.validateAtApproval(1L, somePost, null, null))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("terminus");
    }

    @Test
    void validateAtApproval_identityChange_hoO_withAdminPost_throws() {
        PostAuthorityConfiguration config = Mockito.mock(PostAuthorityConfiguration.class);
        when(authorityConfigRepository.findByPost_IdAndAuthorityTypeAndEffectiveToIsNullAndDeletedAtIsNull(
                1L, PostAuthorityType.HEAD_OF_ORGANISATION))
                .thenReturn(List.of(config));

        PostMaster somePost = post(10L, "P-10");
        // HoO post cannot have an administrative reporting parent (even with null opPost)
        assertThatThrownBy(() -> validator.validateAtApproval(1L, null, somePost, null))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("terminus");
    }

    @Test
    void validateAtApproval_identityChange_hoO_withAcceptingPost_throws() {
        PostAuthorityConfiguration config = Mockito.mock(PostAuthorityConfiguration.class);
        when(authorityConfigRepository.findByPost_IdAndAuthorityTypeAndEffectiveToIsNullAndDeletedAtIsNull(
                1L, PostAuthorityType.HEAD_OF_ORGANISATION))
                .thenReturn(List.of(config));

        PostMaster somePost = post(10L, "P-10");
        // HoO post cannot have an accepting-authority parent
        assertThatThrownBy(() -> validator.validateAtApproval(1L, null, null, somePost))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("terminus");
    }

    @Test
    void validateAtApproval_identityChange_hoO_allLinksNull_noException() {
        PostAuthorityConfiguration config = Mockito.mock(PostAuthorityConfiguration.class);
        when(authorityConfigRepository.findByPost_IdAndAuthorityTypeAndEffectiveToIsNullAndDeletedAtIsNull(
                1L, PostAuthorityType.HEAD_OF_ORGANISATION))
                .thenReturn(List.of(config));

        // HoO with all three links null is the valid terminus state
        assertThatCode(() -> validator.validateAtApproval(1L, null, null, null))
                .doesNotThrowAnyException();
    }

    // ---------------------------------------------------------------- helpers

    private static PostMaster post(Long id, String postCode) {
        PostMaster p = new PostMaster(postCode, postCode + " Title",
                new in.gov.jci.hrms.entity.Department("D", "Dept"),
                new in.gov.jci.hrms.entity.Designation("Title"), true);
        ReflectionTestUtils.setField(p, "id", id);
        return p;
    }
}
