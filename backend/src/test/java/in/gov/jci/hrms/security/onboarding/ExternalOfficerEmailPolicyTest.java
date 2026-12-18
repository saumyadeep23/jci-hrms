package in.gov.jci.hrms.security.onboarding;
import in.gov.jci.hrms.entity.*;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import static org.assertj.core.api.Assertions.*;

class ExternalOfficerEmailPolicyTest {
    private Employee officer(String email,boolean verified) {
        Employee e=new Employee("EXT-0001","External","Officer",email,LocalDate.of(2026,12,1),new Department("VIG","Vigilance"),new Designation("CVO"));
        e.setOfficialEmail(email);
        e.configureExternalOfficer("Parent CPSE","Director","ORDER/1","order.pdf",LocalDate.of(2026,12,1),LocalDate.of(2027,3,31),"E9",verified?email:null,"HR");
        return e;
    }
    @Test void verifiedParentOfficialEmailSupportsPrivilegedOnboarding() {
        Employee e=officer("cvo@parent.gov.in",true);
        assertThat(OnboardingEmailPolicy.address(e)).isEqualTo("cvo@parent.gov.in");
        assertThat(OnboardingEmailPolicy.personalAccount(e,"cvo@parent.gov.in")).isFalse();
        assertThat(OnboardingEmailPolicy.personalAccount(e,"other@parent.gov.in")).isTrue();
    }
    @Test void unverifiedOutsideEmailRemainsPersonalAndJciEmailStillWorks() {
        Employee e=officer("cvo@parent.gov.in",false);
        assertThat(OnboardingEmailPolicy.personalAccount(e,e.getOfficialEmail())).isTrue();
        e.setOfficialEmail("cvo@jcimail.in");
        assertThat(OnboardingEmailPolicy.personalAccount(e,e.getOfficialEmail())).isFalse();
    }
    @Test void verificationCannotFollowAnEmailAddressChange() {
        Employee e=officer("cvo@parent.gov.in",true); e.setOfficialEmail("another@parent.gov.in");
        assertThat(e.isVerifiedExternalOfficialEmail(e.getOfficialEmail())).isFalse();
    }
    @Test void chargeDatesAndClosureRestrictAuthorityButAllowAuthorisedReimbursementWindow() {
        Employee e=officer("cvo@parent.gov.in",true);
        assertThat(e.hasActiveExternalCharge(LocalDate.of(2026,11,30))).isFalse();
        assertThat(e.hasActiveExternalCharge(LocalDate.of(2026,12,18))).isTrue();
        assertThat(e.hasActiveExternalCharge(LocalDate.of(2027,4,1))).isFalse();
        e.endExternalCharge(LocalDate.of(2026,12,18),LocalDate.of(2027,1,15));
        assertThat(e.hasActiveExternalCharge(LocalDate.of(2026,12,18))).isFalse();
        assertThat(e.hasExternalReimbursementAccess(LocalDate.of(2027,1,1))).isTrue();
        assertThat(e.hasExternalReimbursementAccess(LocalDate.of(2027,1,16))).isFalse();
        assertThat(e.getCpfAcNo()).isNull(); assertThat(e.isNpsEligible()).isFalse(); assertThat(e.isEpsEligible()).isFalse();
    }
}
