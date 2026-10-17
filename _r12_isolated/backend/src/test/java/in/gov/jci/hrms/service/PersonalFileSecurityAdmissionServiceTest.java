package in.gov.jci.hrms.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import in.gov.jci.hrms.entity.DocumentType;
import java.nio.file.*;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

/** P3 fail-closed admission boundary: rejection never returns bytes and every temporary artifact is removed. */
class PersonalFileSecurityAdmissionServiceTest {
 @TempDir Path temp; MalwareScanner scanner=mock(MalwareScanner.class); RedactionPolicyResolver policies=mock(RedactionPolicyResolver.class); DocumentRedactionService redaction=mock(DocumentRedactionService.class); SecurityEventService events=mock(SecurityEventService.class);
 TimeSyncHealthProvider time=mock(TimeSyncHealthProvider.class); PersonalFileSecurityAdmissionService service;
 @BeforeEach void setUp(){ when(time.health()).thenReturn(TimeSyncHealth.HEALTHY); service=new PersonalFileSecurityAdmissionService(scanner,policies,redaction,new TemporarySensitiveFileStore(temp.toString()),events,time); }
 private SecurityAdmissionRequest request(){ return new SecurityAdmissionRequest(1L,2L,mock(DocumentType.class),SecurityAdmissionSource.REPLACEMENT,UUID.randomUUID(),"%PDF-1.4".getBytes(),"application/pdf","v2.pdf"); }
 @Test void maliciousReplacement_isRejectedWithoutContent_andRawTemporaryFileIsRemoved() throws Exception { when(scanner.scan(any())).thenReturn(new MalwareScanResult(MalwareScanOutcome.MALICIOUS,"test","1","1")); SecurityAdmissionResult result=service.admit(request()); assertThat(result.outcome()).isEqualTo(SecurityAdmissionOutcome.REJECTED_MALWARE); assertThat(result.admittedContent()).isNull(); try(var files=Files.list(temp)){assertThat(files).isEmpty();} verify(redaction,never()).redact(any(),any()); }
 @Test void scannerUnavailable_isRejectedFailClosed_beforeRedaction() throws Exception { when(scanner.scan(any())).thenReturn(new MalwareScanResult(MalwareScanOutcome.SCANNER_UNAVAILABLE,"test","1","1")); SecurityAdmissionResult result=service.admit(request()); assertThat(result.outcome()).isEqualTo(SecurityAdmissionOutcome.REJECTED_SECURITY); assertThat(result.admittedContent()).isNull(); try(var files=Files.list(temp)){assertThat(files).isEmpty();} verify(redaction,never()).redact(any(),any()); }
 @Test void unhealthyTime_isRecordedAndRejectedBeforeAnyPayloadIsWritten() throws Exception { when(time.health()).thenReturn(TimeSyncHealth.UNHEALTHY); SecurityAdmissionResult result=service.admit(request()); assertThat(result.outcome()).isEqualTo(SecurityAdmissionOutcome.PROCESSING_FAILED); try(var files=Files.list(temp)){assertThat(files).isEmpty();} verify(scanner,never()).scan(any()); verify(events).record(eq("TIME_SYNC_HEALTH"),eq("HIGH"),anyLong(),anyLong(),any(),eq("TIME_SYNC_UNHEALTHY"),any()); }
}
