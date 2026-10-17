package in.gov.jci.hrms.dto;

import java.time.Instant;
import java.time.LocalDate;

/**
 * One version in a logical document's history. Never carries a storage key, DEK/nonce or vault path. Decision identity/remarks and the content fingerprint are null
 * unless the caller's actor class is HR in scope (the employee never receives HR decision detail: BCR_PENDING visibility of rejection remarks).
 */
public record PersonalFileVersionResponse(Long id, String logicalDocumentId, Integer versionNumber, String documentTypeCode, String documentTypeName,
        String title, String originalFilename, String mimeType, Long fileSizeBytes, String confidentiality,
        LocalDate documentDate, LocalDate effectiveDate, LocalDate expiryDate,
        Instant uploadedAt, String uploadedByEmployeeCode, String verificationStatus, String lifecycleState, boolean currentVersion, Instant supersededAt,
        String decidedByEmployeeCode, Instant decidedAt, String decisionRemarks, String sha256, Long entityVersion,
        PersonalFileCapabilities capabilities) { }
