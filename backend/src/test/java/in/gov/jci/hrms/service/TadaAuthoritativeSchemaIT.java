package in.gov.jci.hrms.service;

import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class TadaAuthoritativeSchemaIT {
    @Autowired TadaJourneyEntitlementAdapter adapter;
    @Autowired GradeScaleMasterRepository grades;
    @Autowired JdbcTemplate sql;
    private final LocalDate date = LocalDate.of(2026, 10, 5);
    @BeforeEach void configureTestOnlyPolicy() {
        // Other non-transactional LTC suites may leave their fixture policy behind.
        // Isolate this test's policy inside its rollback-only transaction.
        sql.execute("update tada_policy set applicable_to='TOUR'");
        sql.execute("insert into tada_policy(policy_code,policy_name,office_order_no,office_order_date,effective_from,status) values ('TEST_AUTHORITATIVE','Test fixture','TEST/ORDER','2017-04-17','2017-04-01','ACTIVE')");
        sql.execute("insert into tada_journey_entitlement(policy_id,grade_scale_id,journey_mode,travel_category,admissible,travel_class_code,travel_class_label) select p.id,g.id,'RAIL','CONVENTIONAL',true,'RAIL_AC_1','AC First' from tada_policy p cross join grade_scale_master g where p.policy_code='TEST_AUTHORITATIVE' and g.scale_code='BLC-C'");
        sql.execute("insert into tada_journey_entitlement(policy_id,grade_scale_id,journey_mode,travel_category,admissible) select p.id,g.id,'AIR','STANDARD',false from tada_policy p cross join grade_scale_master g where p.policy_code='TEST_AUTHORITATIVE' and g.scale_code='E2'");
    }
    private in.gov.jci.hrms.entity.GradeScaleMaster grade(String code) { return grades.findAll().stream().filter(g -> code.equals(g.getScaleCode())).findFirst().orElseThrow(); }
    @Test void resolvesAuthoritativeCategoryAndClassAndVersionZero() {
        var result = adapter.resolve(grade("BLC-C"), "RAIL", "CONVENTIONAL", date);
        assertThat(result.configurationState()).isEqualTo("RESOLVED");
        assertThat(result.classCode()).isEqualTo("RAIL_AC_1");
        assertThat(result.policyVersion()).isZero();
        assertThat(result.journeyRowId()).isNotNull();
    }
    @Test void nonAdmissibleRowFailsClosed() { assertThat(adapter.resolve(grade("E2"),"AIR","STANDARD",date).configurationState()).isEqualTo("NON_ADMISSIBLE"); }
    @Test void missingWaterIsNotInferred() { assertThat(adapter.resolve(grade("E2"),"WATER","STANDARD",date).configurationState()).isEqualTo("UNRESOLVED"); }
    @Test void oldClassAsCategoryDoesNotResolve() { assertThat(adapter.resolve(grade("BLC-C"),"RAIL","AC_1",date).configurationState()).isEqualTo("UNRESOLVED"); }
    @Test void beforePolicyIsNotConfigured() { assertThat(adapter.resolve(grade("BLC-C"),"RAIL","CONVENTIONAL",LocalDate.of(2010,1,1)).configurationState()).isEqualTo("NOT_CONFIGURED"); }
    @Test void disabledRowDoesNotResolve() {
        sql.execute("update tada_journey_entitlement set active=false");
        assertThat(adapter.resolve(grade("BLC-C"),"RAIL","CONVENTIONAL",date).configurationState()).isEqualTo("UNRESOLVED");
    }
    @Test void tourOnlyPolicyDoesNotResolveForLtc() {
        sql.execute("update tada_policy set applicable_to='TOUR'");
        assertThat(adapter.resolve(grade("BLC-C"),"RAIL","CONVENTIONAL",date).configurationState()).isEqualTo("NOT_CONFIGURED");
    }
    @Test void noModeAndAmbiguousPolicyFailClosed() {
        assertThat(adapter.resolveGeneral(grade("BLC-C"),date).resolvable()).isFalse();
        sql.execute("insert into tada_policy(policy_code,policy_name,office_order_no,office_order_date,effective_from,status) values ('TEST_OVERLAP','Overlap','TEST/ORDER','2017-04-17','2017-04-01','ACTIVE')");
        assertThat(adapter.resolve(grade("BLC-C"),"RAIL","CONVENTIONAL",date).configurationState()).isEqualTo("UNRESOLVED");
    }
}
