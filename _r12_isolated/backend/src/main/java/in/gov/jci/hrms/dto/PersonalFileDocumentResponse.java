package in.gov.jci.hrms.dto;

import java.time.Instant;
import java.time.LocalDate;

/** Additive over the P1 shape (the PIMS verification page consumes id/title/documentTypeName/verificationStatus/currentVersion). */
public record PersonalFileDocumentResponse(Long id, String documentTypeCode, String documentTypeName,
        String title, String originalFilename, String mimeType, Long fileSizeBytes, String sha256,
        String confidentiality, LocalDate documentDate, LocalDate effectiveDate, LocalDate expiryDate,
        Instant uploadedAt, boolean verified, String verificationStatus, Long entityVersion,
        String logicalDocumentId, Integer versionNumber, boolean currentVersion, Instant supersededAt,
        String lifecycleState, boolean replacementPending,
        PersonalFileCapabilities capabilities) { }
