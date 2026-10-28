package in.gov.jci.hrms.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.io.IOException;
import java.util.UUID;

/** Idempotent, durable post-commit cleanup; a database rollback never deletes draft files. */
@Service
public class MedicalDraftDocumentCleanupService {
    private final JdbcTemplate jdbc;
    private final DocumentStorageService storage;

    public MedicalDraftDocumentCleanupService(JdbcTemplate jdbc, DocumentStorageService storage) {
        this.jdbc = jdbc;
        this.storage = storage;
    }

    @Scheduled(fixedDelayString = "${hrms.medical.draft-cleanup-delay-ms:60000}")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void processPending() {
        var jobs = jdbc.queryForList("SELECT id,storage_key,operation_id FROM medical_draft_document_cleanup "
                + "WHERE completed_at IS NULL ORDER BY id LIMIT 100 FOR UPDATE SKIP LOCKED");
        for (var job : jobs) {
            Long id = ((Number) job.get("id")).longValue();
            try {
                var result = storage.purge(new DocumentStorageService.PurgeRequest(
                        (String) job.get("storage_key"), (UUID) job.get("operation_id")));
                if (!result.succeeded()) throw new IOException("Cleanup incomplete");
                jdbc.update("UPDATE medical_draft_document_cleanup SET completed_at=now(),attempts=attempts+1,last_failure=NULL WHERE id=?", id);
            } catch (IOException | RuntimeException ex) {
                // Persist the retry without exposing document paths or medical data in the failure code.
                jdbc.update("UPDATE medical_draft_document_cleanup SET attempts=attempts+1,last_failure='STORAGE_PURGE_FAILED' WHERE id=?", id);
            }
        }
    }
}
