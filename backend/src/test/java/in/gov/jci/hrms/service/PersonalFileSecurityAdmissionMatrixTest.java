package in.gov.jci.hrms.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import in.gov.jci.hrms.entity.DocumentType;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;

/** Dedicated P3 scanner/redaction/temporary-content matrix, using synthetic content only. */
@ExtendWith(MockitoExtension.class)
class PersonalFileSecurityAdmissionMatrixTest {
    @TempDir Path temp;
    @Mock MalwareScanner scanner; @Mock RedactionPolicyResolver policies; @Mock DocumentRedactionService redaction;
    @Mock SecurityEventService events; @Mock TimeSyncHealthProvider time; @Mock DocumentType type;
    PersonalFileSecurityAdmissionService service;
    private final UUID correlation=UUID.fromString("00000000-0000-0000-0000-000000000901");
    @BeforeEach void setUp() { when(time.health()).thenReturn(TimeSyncHealth.HEALTHY); service=new PersonalFileSecurityAdmissionService(scanner,policies,redaction,new TemporarySensitiveFileStore(temp.toString()),events,time); }
    private SecurityAdmissionRequest request() { return new SecurityAdmissionRequest(901L,902L,type,SecurityAdmissionSource.REPLACEMENT,correlation,"SYNTHETIC-IDENTITY-9999".getBytes(),"application/pdf","synthetic.pdf"); }
    private void assertEmptyTemp() throws Exception { try(Stream<Path> files=Files.list(temp)){assertThat(files).isEmpty();} }
    private void cleanScanner() { when(scanner.scan(any(Path.class))).thenReturn(new MalwareScanResult(MalwareScanOutcome.CLEAN,"test","1","1")); }

    @ParameterizedTest
    @EnumSource(value=MalwareScanOutcome.class,names={"MALICIOUS","SUSPICIOUS","ERROR","TIMEOUT","SCANNER_UNAVAILABLE"})
    void everyNonCleanScannerOutcomeFailsClosedAndCleansTemporaryContent(MalwareScanOutcome outcome) throws Exception {
        when(scanner.scan(any(Path.class))).thenReturn(new MalwareScanResult(outcome,"test","1","1"));
        SecurityAdmissionResult result=service.admit(request());
        assertThat(result.outcome()).isIn(SecurityAdmissionOutcome.REJECTED_MALWARE,SecurityAdmissionOutcome.REJECTED_SECURITY);
        assertThat(result.admittedContent()).isNull(); assertThat(result.reasonCode()).doesNotContain("SYNTHETIC-IDENTITY");
        assertEmptyTemp(); verify(redaction,never()).redact(any(Path.class),any());
    }
    @Test void cleanNotRequiredAdmissionReturnsOnlyAcceptedBytesAndCleansTemporaryContent() throws Exception {
        cleanScanner(); RedactionPolicy policy=new RedactionPolicy(true,"MASK-TEST"); when(policies.resolve(type)).thenReturn(policy);
        doAnswer(i -> { Path raw=i.getArgument(0); Path safe=Files.createTempFile(raw.getParent(),"sanitized-",".bin"); Files.writeString(safe,"MASKED-LAST-FOUR-9999"); return new RedactionResult(RedactionOutcome.REDACTED,safe,"MASK-TEST"); }).when(redaction).redact(any(Path.class),eq(policy));
        SecurityAdmissionResult result=service.admit(request());
        assertThat(result.outcome()).isEqualTo(SecurityAdmissionOutcome.ADMITTED); assertThat(new String(result.admittedContent())).contains("9999").doesNotContain("SYNTHETIC-IDENTITY-9999");
        assertEmptyTemp(); verify(events).record(eq("SECURITY_ADMISSION"),eq("INFO"),eq(901L),eq(902L),eq(correlation),eq("ADMITTED"),anyMap());
    }
    @Test void redactionReviewRequiredFailsClosedAndCleansTemporaryContent() throws Exception {
        cleanScanner(); RedactionPolicy policy=new RedactionPolicy(true,"TEST"); when(policies.resolve(type)).thenReturn(policy);
        doAnswer(i -> new RedactionResult(RedactionOutcome.REVIEW_REQUIRED,null,"TEST")).when(redaction).redact(any(Path.class),eq(policy));
        SecurityAdmissionResult result=service.admit(request());
        assertThat(result.outcome()).isEqualTo(SecurityAdmissionOutcome.REVIEW_REQUIRED); assertThat(result.admittedContent()).isNull(); assertEmptyTemp();
    }
    @Test void redactionFailureFailsClosedAndCleansTemporaryContent() throws Exception {
        cleanScanner(); RedactionPolicy policy=new RedactionPolicy(true,"TEST"); when(policies.resolve(type)).thenReturn(policy);
        doAnswer(i -> new RedactionResult(RedactionOutcome.FAILED,null,"TEST")).when(redaction).redact(any(Path.class),eq(policy));
        SecurityAdmissionResult result=service.admit(request());
        assertThat(result.outcome()).isEqualTo(SecurityAdmissionOutcome.REJECTED_SECURITY); assertThat(result.admittedContent()).isNull(); assertEmptyTemp();
    }
    @Test void unknownTimeHealthFailsClosedBeforePayloadTemporaryFileExists() throws Exception {
        when(time.health()).thenReturn(TimeSyncHealth.UNKNOWN);
        SecurityAdmissionResult result=service.admit(request());
        assertThat(result.outcome()).isEqualTo(SecurityAdmissionOutcome.PROCESSING_FAILED); assertEmptyTemp(); verifyNoInteractions(scanner,redaction,policies);
    }
}
