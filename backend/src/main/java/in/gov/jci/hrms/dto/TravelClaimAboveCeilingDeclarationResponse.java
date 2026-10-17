package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.TravelClaimAboveCeilingDeclaration;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record TravelClaimAboveCeilingDeclarationResponse(
        Long id,
        Long claimId,
        Long calculationSnapshotId,
        Integer calculationSnapshotVersion,
        String componentType,
        Long legId,
        Long stayId,
        Long daClaimLineId,
        LocalDate tourDate,
        BigDecimal claimedAmount,
        BigDecimal ceilingAmount,
        String reason,
        Long supportingDocumentId,
        String status,
        Instant declaredAt,
        String declaredByEmployeeCode
) {
    public static TravelClaimAboveCeilingDeclarationResponse from(TravelClaimAboveCeilingDeclaration d) {
        return new TravelClaimAboveCeilingDeclarationResponse(
                d.getId(), d.getClaim().getId(),
                d.getCalculationSnapshot().getId(), d.getCalculationSnapshot().getSnapshotVersion(),
                d.getComponentType(),
                d.getLeg() != null ? d.getLeg().getId() : null,
                d.getStay() != null ? d.getStay().getId() : null,
                d.getDaClaimLine() != null ? d.getDaClaimLine().getId() : null,
                d.getTourDate(), d.getClaimedAmount(), d.getCeilingAmount(), d.getReason(),
                d.getSupportingDocument().getId(), d.getStatus(), d.getDeclaredAt(),
                d.getDeclaredBy().getEmployeeCode());
    }
}
