package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(name = "leave_sanction_rules")
public class LeaveSanctionRule {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name="rule_code", nullable=false) private String ruleCode;
    @Column(nullable=false) private String description;
    @Column(name="office_category", nullable=false) private String officeCategory;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="applicant_functional_role_id") private FunctionalRoleMaster applicantFunctionalRole;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="department_id") private Department department;
    @Column(name="designation_level_from") private Integer designationLevelFrom;
    @Column(name="designation_level_to") private Integer designationLevelTo;
    @Column(name="authority_resolver_type", nullable=false) private String authorityResolverType;
    @ManyToOne(fetch=FetchType.LAZY, optional=false) @JoinColumn(name="sanction_functional_role_id") private FunctionalRoleMaster sanctionFunctionalRole;
    @Column(name="authority_scope_mode", nullable=false) private String authorityScopeMode;
    @Column(name="routing_mode", nullable=false) private String routingMode;
    @Column(nullable=false) private int priority;
    @Column(name="effective_from", nullable=false) private LocalDate effectiveFrom;
    @Column(name="effective_to") private LocalDate effectiveTo;
    @Column(nullable=false) private String status;
    @Column(name="source_type", nullable=false) private String sourceType;
    @Column(name="source_reference", nullable=false) private String sourceReference;
    @Column(name="source_date", nullable=false) private LocalDate sourceDate;
    @Column(nullable=false) private int version;
    public LeaveSanctionRule() {}
    public Long getId(){return id;} public String getRuleCode(){return ruleCode;} public String getDescription(){return description;}
    public String getOfficeCategory(){return officeCategory;} public FunctionalRoleMaster getApplicantFunctionalRole(){return applicantFunctionalRole;}
    public Department getDepartment(){return department;} public Integer getDesignationLevelFrom(){return designationLevelFrom;}
    public Integer getDesignationLevelTo(){return designationLevelTo;} public String getAuthorityResolverType(){return authorityResolverType;}
    public FunctionalRoleMaster getSanctionFunctionalRole(){return sanctionFunctionalRole;} public String getAuthorityScopeMode(){return authorityScopeMode;}
    public String getRoutingMode(){return routingMode;} public int getPriority(){return priority;} public LocalDate getEffectiveFrom(){return effectiveFrom;}
    public LocalDate getEffectiveTo(){return effectiveTo;} public String getStatus(){return status;} public String getSourceType(){return sourceType;}
    public String getSourceReference(){return sourceReference;} public LocalDate getSourceDate(){return sourceDate;} public int getVersion(){return version;}
}
