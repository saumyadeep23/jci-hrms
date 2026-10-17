package in.gov.jci.hrms.service;

import java.io.IOException;
import java.util.UUID;

/**
 * Pluggable binary storage for uploaded documents - PIMS_SPEC.md Section 3.C.
 * DocumentUploadService owns key generation/validation; implementations
 * just persist bytes at the given key and make them retrievable by it.
 * LocalStorageServiceImpl is the only implementation today; an S3-backed
 * one can be swapped in later without touching DocumentUploadService.
 */
public interface DocumentStorageService {

    void store(String key, byte[] content) throws IOException;

    /** Read only through a domain endpoint that has already checked ownership/scope. */
    byte[] read(String key) throws IOException;

    /**
     * Executes an already-authorised, server-owned authoritative-object purge.
     * This deliberately has no business-authorisation semantics and never accepts a
     * filesystem path: callers supply the canonical storage key plus an operation
     * correlation for durable orchestration evidence. Implementations must make a
     * repeated request a safe success and must not decrypt material to remove it.
     */
    PurgeResult purge(PurgeRequest request) throws IOException;

    record PurgeRequest(String storageKey, UUID operationId) {
        public PurgeRequest {
            if (storageKey == null || storageKey.isBlank()) throw new IllegalArgumentException("Storage key is required");
            if (operationId == null) throw new IllegalArgumentException("Purge operation id is required");
        }
    }

    record PurgeResult(PurgeOutcome outcome, UUID operationId) {
        public boolean succeeded() { return outcome == PurgeOutcome.PURGED || outcome == PurgeOutcome.ALREADY_ABSENT; }
    }

    enum PurgeOutcome { PURGED, ALREADY_ABSENT }
}
