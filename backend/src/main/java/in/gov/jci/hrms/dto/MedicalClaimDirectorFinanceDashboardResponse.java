package in.gov.jci.hrms.dto;

import java.util.List;

public record MedicalClaimDirectorFinanceDashboardResponse(long awaitingConcurrenceCount, List<Long> awaitingClaimIds) {
}
