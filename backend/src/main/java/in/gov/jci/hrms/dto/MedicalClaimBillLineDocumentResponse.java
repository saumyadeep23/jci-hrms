package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MedicalClaimBillLineDocument;

public record MedicalClaimBillLineDocumentResponse(
        Long id,
        Long claimDocumentId,
        String documentType,
        Integer pageStart,
        Integer pageEnd
) {
    public static MedicalClaimBillLineDocumentResponse from(MedicalClaimBillLineDocument link) {
        return new MedicalClaimBillLineDocumentResponse(
                link.getId(),
                link.getClaimDocument().getId(),
                link.getClaimDocument().getDocumentType().name(),
                link.getPageStart(),
                link.getPageEnd());
    }
}
