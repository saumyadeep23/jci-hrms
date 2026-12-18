package in.gov.jci.hrms.service;
import in.gov.jci.hrms.dto.TravelClaimRequest;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.LocalDate;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativeTourClaimTest {
    final TravelClaimRepository repository=mock(TravelClaimRepository.class);
    final TravelClaimDocumentRepository docs=mock(TravelClaimDocumentRepository.class);
    final TravelClaimService service=new TravelClaimService(repository,mock(TravelClaimActionRepository.class),mock(EmployeeRepository.class),
        mock(TravelClaimJourneyLegRepository.class),mock(TravelClaimOvernightStayRepository.class),docs,
        mock(TravelClaimAboveCeilingService.class),mock(ClaimSupplementaryBillRepository.class));
    TravelClaim claim;
    @BeforeEach void setup() {
        var e=new Employee("E1","Test","Official","test@example.com",LocalDate.of(2020,1,1),new Department("IT","IT"),new Designation("Manager"));
        ReflectionTestUtils.setField(e,"id",1L);
        claim=new TravelClaim();ReflectionTestUtils.setField(claim,"id",10L);claim.setEmployee(e);claim.setEmployeeCode("E1");
        claim.setPurpose("Official review");claim.setPriorApprovalReference("TOUR/2026/1000");claim.setPriorApprovalDate(LocalDate.of(2026,12,1));
        claim.setTourStartDate(LocalDate.of(2026,12,2));claim.setTourEndDate(LocalDate.of(2026,12,3));claim.setTourNature("OUTSTATION");
        claim.setFromStation("Kolkata");claim.setToStation("Delhi");claim.setTourRequestId(99L);
        when(repository.findByIdForUpdate(10L)).thenReturn(Optional.of(claim));
    }
    @Test void nativeSanctionReplacesDuplicateApprovalDocument() {
        assertThat(service.submit(10L,"E1","submit-1").status()).isEqualTo("SUBMITTED");
        verifyNoInteractions(docs);
    }
    @Test void manualClaimStillRequiresUploadedApproval() {
        claim.setTourRequestId(null);
        assertThatThrownBy(()->service.submit(10L,"E1","submit-1")).hasMessageContaining("tour/prior approval evidence");
    }
    @Test void linkedApprovalReferenceCannotBeOverwritten() {
        var req=new TravelClaimRequest("OTHER-REF",null,null,null,null,null,null,null,null);
        assertThatThrownBy(()->service.updateDraft(10L,req,"E1")).hasMessageContaining("Sanction details cannot be changed");
    }
    @Test void nativeMultiDayLocalTourCanClaimWithoutOvernightStay() {
        claim.setTourNature("LOCAL_TOUR");
        assertThat(service.submit(10L,"E1","submit-1").status()).isEqualTo("SUBMITTED");
    }
}
