package in.gov.jci.hrms.service;

import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Uses the isolated test PostgreSQL database and the same read-only boundary as the GET request. */
@SpringBootTest
class TravelClaimTourLocationReadOnlyIT {
    @Autowired private TravelClaimTourLocationService service;

    @Test
    @Transactional(readOnly = true)
    void listInReadOnlyTransactionReturnsBusinessErrorForMissingClaimInsteadOfLockFailure() {
        // PostgreSQL rejects SELECT FOR UPDATE even when no row matches. No writable fixture
        // transaction may surround this request, as that would conceal the original defect.
        assertThatThrownBy(() -> service.list(Long.MAX_VALUE, "2801"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessage("Travel claim not found");
    }
}
