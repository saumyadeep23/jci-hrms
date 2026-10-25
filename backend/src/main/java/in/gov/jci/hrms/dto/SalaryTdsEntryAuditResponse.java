package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.SalaryTdsEntryAudit;

import java.math.BigDecimal;
import java.time.Instant;

public record SalaryTdsEntryAuditResponse(
        String actionType, String actorName, Instant actorAt, BigDecimal oldFinalTds, BigDecimal newFinalTds, String reason) {

    public static SalaryTdsEntryAuditResponse from(SalaryTdsEntryAudit audit) {
        return new SalaryTdsEntryAuditResponse(audit.getActionType().name(), audit.getActor().getFullName(), audit.getActorAt(),
                audit.getOldFinalTds(), audit.getNewFinalTds(), audit.getReason());
    }
}
