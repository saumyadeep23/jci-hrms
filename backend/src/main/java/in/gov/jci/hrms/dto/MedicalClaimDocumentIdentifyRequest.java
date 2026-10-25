package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MedicalClaimDocumentType;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

public record MedicalClaimDocumentIdentifyRequest(
        @NotNull MedicalClaimDocumentType documentType,
        Integer pageStart,
        Integer pageEnd,
        String providerName,
        LocalDate documentDate,
        String invoiceNumber,
        BigDecimal amount) {
}
