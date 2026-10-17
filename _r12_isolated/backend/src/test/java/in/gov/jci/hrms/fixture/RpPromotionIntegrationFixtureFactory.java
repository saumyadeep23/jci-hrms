package in.gov.jci.hrms.fixture;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import java.time.LocalDate;
import org.springframework.stereotype.Component;

/** Disposable Testcontainers-only promotion fixture; composes the established R08 data factory. */
@Component
public class RpPromotionIntegrationFixtureFactory {
 private final RpTestFixtureFactory base; private final PostIncumbencyRepository incumbencies; private final PostScaleGroupAssignmentRepository groupAssignments; private final PostMasterRepository posts;
 public RpPromotionIntegrationFixtureFactory(RpTestFixtureFactory base,PostIncumbencyRepository incumbencies,PostScaleGroupAssignmentRepository groupAssignments,PostMasterRepository posts){this.base=base;this.incumbencies=incumbencies;this.groupAssignments=groupAssignments;this.posts=posts;}
 public Scenario create(){var f=base.create(2);var source=f.seats().get(0);var employee=f.candidates().get(0);source.setVacancyStatus(VacancyStatus.OCCUPIED);posts.saveAndFlush(source);incumbencies.saveAndFlush(new PostIncumbency(source,employee,AssignmentType.SUBSTANTIVE,LocalDate.now().minusDays(30)));return new Scenario(f,source,employee);}
 /** Resolves the persisted effective group instead of manufacturing one in test state. */
 public SanctionedScaleGroup effectiveTargetGroup(PostMaster target,LocalDate effectiveDate){return groupAssignments.findEffectiveForPost(target.getId(),effectiveDate).orElseThrow(()->new IllegalStateException("Fixture target has no effective sanctioned-scale-group assignment")).getGroup();}
 public record Scenario(RpTestFixtureFactory.Fixture identities,PostMaster source,Employee employee){}
}
