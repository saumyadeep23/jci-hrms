package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.TravelClassMaster;
import in.gov.jci.hrms.repository.TravelClassMasterRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class TravelClassMasterServiceTest {
    private final TravelClassMasterRepository repository = mock(TravelClassMasterRepository.class);
    private final TravelClassMasterService service = new TravelClassMasterService(repository);

    private TravelClassMaster row(String mode, String group, String code, Integer rank) {
        TravelClassMaster row = new TravelClassMaster();
        ReflectionTestUtils.setField(row, "journeyMode", mode);
        ReflectionTestUtils.setField(row, "travelCategory", group);
        ReflectionTestUtils.setField(row, "classCode", code);
        ReflectionTestUtils.setField(row, "classLabel", code);
        ReflectionTestUtils.setField(row, "eligibilityRank", rank);
        return row;
    }
    private void master(TravelClassMaster... rows) {
        when(repository.findByActiveTrueOrderByJourneyModeAscTravelCategoryAscDisplayOrderAsc()).thenReturn(List.of(rows));
    }

    @Test void lowerAndEqualRailClassesAreWithinEntitlement() {
        master(row("RAIL", "SLEEPER", "3AC", 3), row("RAIL", "SLEEPER", "2AC", 4));
        assertThat(service.compare("RAIL", "CONVENTIONAL", "3AC", "AC2", "AC II Tier").state()).isEqualTo("WITHIN_ENTITLEMENT");
        assertThat(service.compare("RAIL", "SLEEPER", "2AC", "2AC", "AC II Tier").state()).isEqualTo("WITHIN_ENTITLEMENT");
    }
    @Test void higherRailClassIsFlaggedWithBothRanks() {
        master(row("RAIL", "SLEEPER", "1AC", 5), row("RAIL", "SLEEPER", "2AC", 4));
        var result = service.compare("RAIL", "SLEEPER", "1AC", "2AC", null);
        assertThat(result.state()).isEqualTo("ABOVE_ENTITLED_CLASS");
        assertThat(result.reason()).contains("rank 5", "rank 4", "pending verification");
    }
    @Test void airUsesItsOwnRanksAndLegacyLabelFallback() {
        master(row("AIR", "STANDARD", "ECONOMY", 1), row("AIR", "STANDARD", "BUSINESS", 3));
        assertThat(service.compare("AIR", "STANDARD", "BUSINESS", "legacy-code", "Economy Class").state()).isEqualTo("ABOVE_ENTITLED_CLASS");
    }
    @Test void chairCarUsesDatabaseRanksRatherThanHardcodedOrder() {
        master(row("RAIL", "CHAIR_CAR", "CC", 3), row("RAIL", "CHAIR_CAR", "EV", 4), row("RAIL", "CHAIR_CAR", "EC", 5));
        assertThat(service.compare("RAIL", "CHAIR_CAR", "EV", "EC", null).state()).isEqualTo("WITHIN_ENTITLEMENT");
        assertThat(service.compare("RAIL", "CHAIR_CAR", "EC", "CC", null).state()).isEqualTo("ABOVE_ENTITLED_CLASS");
    }
    @Test void missingRankRemainsUnresolvedEvenForEqualClasses() {
        master(row("RAIL", "CHAIR_CAR", "EV", null));
        assertThat(service.compare("RAIL", "CHAIR_CAR", "EV", "EV", null).state()).isEqualTo("UNRESOLVED");
    }
    @Test void doesNotCompareAcrossCategoriesOrAcceptUnlistedClasses() {
        master(row("RAIL", "SLEEPER", "2AC", 4), row("RAIL", "CHAIR_CAR", "CC", 3));
        assertThat(service.compare("RAIL", "SLEEPER", "CC", "2AC", null).state()).isEqualTo("UNRESOLVED");
        assertThat(service.compare("RAIL", "SLEEPER", "UNKNOWN", "2AC", null).state()).isEqualTo("UNRESOLVED");
    }
    @Test void rejectsConflictingEntitlementCodeAndLabel() {
        master(row("RAIL", "SLEEPER", "1AC", 5), row("RAIL", "SLEEPER", "2AC", 4));
        assertThat(service.compare("RAIL", "SLEEPER", "2AC", "1AC", "AC II Tier").reason()).contains("different master classes");
    }
    @Test void legacySleeperClassAndEntitlementCategoryAliasesAreSupported() {
        assertThat(TravelClassMasterService.entitlementCategory("RAIL", "SLEEPER")).isEqualTo("CONVENTIONAL");
        master(row("RAIL", "SLEEPER", "SL", 2), row("RAIL", "SLEEPER", "2AC", 4));
        assertThat(service.compare("RAIL", "CONVENTIONAL", "SLEEPER", "AC_2_TIER", "AC II Tier").state()).isEqualTo("WITHIN_ENTITLEMENT");
    }
}
