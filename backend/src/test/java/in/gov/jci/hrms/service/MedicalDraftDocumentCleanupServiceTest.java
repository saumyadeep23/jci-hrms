package in.gov.jci.hrms.service;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class MedicalDraftDocumentCleanupServiceTest {
    @Test
    void failedPurgeRemainsRetryableAndAlreadyAbsentIsSuccessful() throws Exception {
        var jdbc = mock(JdbcTemplate.class);
        var storage = mock(DocumentStorageService.class);
        UUID operation = UUID.randomUUID();
        when(jdbc.queryForList(anyString())).thenReturn(List.of(Map.of("id",1L,"storage_key","documents/draft.pdf","operation_id",operation)));
        var request = new DocumentStorageService.PurgeRequest("documents/draft.pdf",operation);
        when(storage.purge(request)).thenThrow(new IOException("Storage unavailable"))
                .thenReturn(new DocumentStorageService.PurgeResult(DocumentStorageService.PurgeOutcome.ALREADY_ABSENT,operation));
        var cleanup = new MedicalDraftDocumentCleanupService(jdbc,storage);
        cleanup.processPending();
        verify(jdbc).update(contains("STORAGE_PURGE_FAILED"),eq(1L));
        verify(jdbc,never()).update(contains("completed_at=now()"),eq(1L));
        cleanup.processPending();
        verify(jdbc).update(contains("completed_at=now()"),eq(1L));
        verify(storage,times(2)).purge(request);
    }
}
