package in.gov.jci.hrms.dto;
import in.gov.jci.hrms.entity.LeaveSanctionRule;
import java.time.LocalDate;
public record LeaveSanctionRuleResponse(Long id,String ruleCode,String description,String officeCategory,
        String applicantFunctionalRole,String department,Integer designationLevelFrom,Integer designationLevelTo,
        String authorityResolverType,String sanctionFunctionalRole,String authorityScopeMode,int priority,
        LocalDate effectiveFrom,LocalDate effectiveTo,String status,String sourceReference,LocalDate sourceDate,int version) {
 public static LeaveSanctionRuleResponse from(LeaveSanctionRule r){return new LeaveSanctionRuleResponse(r.getId(),r.getRuleCode(),r.getDescription(),r.getOfficeCategory(),r.getApplicantFunctionalRole()!=null?r.getApplicantFunctionalRole().getRoleCode():null,r.getDepartment()!=null?r.getDepartment().getName():null,r.getDesignationLevelFrom(),r.getDesignationLevelTo(),r.getAuthorityResolverType(),r.getSanctionFunctionalRole().getRoleCode(),r.getAuthorityScopeMode(),r.getPriority(),r.getEffectiveFrom(),r.getEffectiveTo(),r.getStatus(),r.getSourceReference(),r.getSourceDate(),r.getVersion());}
}
