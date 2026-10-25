package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MedicalClaimDocument;
import in.gov.jci.hrms.entity.MedicalDocumentExtractionStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Employee portal: one evidence document linked to a {@code MedicalClaim} (MED-2). */
public record MedicalClaimDocumentResponse(
        Long id,
        Long claimId,
        String documentType,
        Integer pageStart,
        Integer pageEnd,
        String identificationStatus,
        String providerName,
        LocalDate documentDate,
        String invoiceNumber,
        BigDecimal amount,
        MedicalDocumentExtractionStatus extractionStatus,
        String extractionReasonCode,
        String extractedProviderName,
        LocalDate extractedDocumentDate,
        String extractedInvoiceNumber,
        BigDecimal extractedAmount,
        BigDecimal extractionConfidence,
        Long employeeDocumentId,
        String originalFilename,
        String mimeType,
        Long fileSizeBytes,
        Instant uploadedAt,
        String uploadedByEmployeeCode) {

    public static MedicalClaimDocumentResponse from(MedicalClaimDocument doc) {
        return new MedicalClaimDocumentResponse(
                doc.getId(),
                doc.getClaim().getId(),
                doc.getDocumentType().name(),
                doc.getPageStart(),
                doc.getPageEnd(),
                doc.getIdentificationStatus().name(),
                doc.getProviderName(),
                doc.getDocumentDate(),
                doc.getInvoiceNumber(),
                doc.getAmount(),
                doc.getExtractionStatus(),
                doc.getExtractionReasonCode(),
                doc.getExtractedProviderName(),
                doc.getExtractedDocumentDate(),
                doc.getExtractedInvoiceNumber(),
                doc.getExtractedAmount(),
                doc.getExtractionConfidence(),
                doc.getEmployeeDocument().getId(),
                doc.getEmployeeDocument().getOriginalFilename() != null
                        ? doc.getEmployeeDocument().getOriginalFilename() : doc.getEmployeeDocument().getDocumentTitle(),
                doc.getEmployeeDocument().getMimeType(),
                doc.getEmployeeDocument().getFileSizeBytes(),
                doc.getUploadedAt(),
                doc.getUploadedBy().getEmployeeCode());
    }
}
