package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name="leave_application_route_steps")
public class LeaveApplicationRouteStep {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="leave_application_id") private LeaveApplication leaveApplication;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="station_leave_request_id") private StationLeaveRequest stationLeaveRequest;
    @Column(name="sequence_no",nullable=false) private int sequenceNo;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="authority_employee_id") private Employee authorityEmployee;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="authority_post_id") private PostMaster authorityPost;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="authority_functional_role_id") private FunctionalRoleMaster authorityFunctionalRole;
    @Column(name="step_type",nullable=false) private String stepType;
    @Column(name="step_status",nullable=false) private String stepStatus="PENDING";
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="rule_id") private LeaveSanctionRule rule;
    @Column(name="rule_version",nullable=false) private int ruleVersion;
    @Column(name="source_reference",nullable=false) private String sourceReference;
    @Column(name="snapshotted_at",nullable=false) private Instant snapshottedAt=Instant.now();
    @Column(name="applicant_employee_code") private String applicantEmployeeCode;
    @Column(name="applicant_post_code") private String applicantPostCode;
    @Column(name="applicant_designation_title") private String applicantDesignationTitle;
    @Column(name="applicant_scale_code") private String applicantScaleCode;
    @Column(name="applicant_department_code") private String applicantDepartmentCode;
    @Column(name="posting_code") private String postingCode;
    @Column(name="authority_employee_code") private String authorityEmployeeCode;
    @Column(name="authority_post_code") private String authorityPostCode;
    @Column(name="authority_designation_title") private String authorityDesignationTitle;
    @Column(name="authority_type") private String authorityType;
    @Column(name="functional_charge_code") private String functionalChargeCode;
    @Column(name="business_date") private java.time.LocalDate businessDate;
    protected LeaveApplicationRouteStep() {}
    public LeaveApplicationRouteStep(LeaveApplication leave, StationLeaveRequest station, int sequence, Employee employee,
            PostMaster post, FunctionalRoleMaster role, String type, LeaveSanctionRule rule) {
        leaveApplication=leave; stationLeaveRequest=station; sequenceNo=sequence; authorityEmployee=employee;
        authorityPost=post; authorityFunctionalRole=role; stepType=type; this.rule=rule;
        ruleVersion=rule.getVersion(); sourceReference=rule.getSourceReference();
    }
    public LeaveApplicationRouteStep(LeaveApplication leave, StationLeaveRequest station, int sequence, Employee employee,
            PostMaster post, FunctionalRoleMaster role, String type, LeaveSanctionRule rule,
            in.gov.jci.hrms.service.LeaveSanctionAuthorityResolver.Resolution resolution, java.time.LocalDate date) {
        this(leave,station,sequence,employee,post,role,type,rule);
        applicantEmployeeCode=resolution.applicant().getEmployeeCode();
        applicantPostCode=resolution.applicantPost().getPostCode();
        applicantDesignationTitle=resolution.applicantPost().getDesignation().getTitle();
        applicantScaleCode=resolution.applicantPost().getDesignation().getGradeScale().getScaleCode();
        applicantDepartmentCode=resolution.applicantPost().getDepartment().getCode();
        postingCode=resolution.posting().code(); authorityEmployeeCode=employee.getEmployeeCode();
        authorityPostCode=post!=null?post.getPostCode():null;
        authorityDesignationTitle=post!=null&&post.getDesignation()!=null?post.getDesignation().getTitle():employee.getDesignation()!=null?employee.getDesignation().getTitle():null;
        authorityType=resolution.authority().resolutionType();
        functionalChargeCode="FUNCTIONAL_CHARGE".equals(authorityType)&&role!=null?role.getRoleCode():null;
        businessDate=date;
    }
    public Long getId(){return id;} public int getSequenceNo(){return sequenceNo;} public Employee getAuthorityEmployee(){return authorityEmployee;}
    public PostMaster getAuthorityPost(){return authorityPost;} public FunctionalRoleMaster getAuthorityFunctionalRole(){return authorityFunctionalRole;}
    public String getStepType(){return stepType;} public String getStepStatus(){return stepStatus;} public LeaveSanctionRule getRule(){return rule;}
    public int getRuleVersion(){return ruleVersion;} public String getSourceReference(){return sourceReference;} public Instant getSnapshottedAt(){return snapshottedAt;}
    public String getAuthorityPostCode(){return authorityPostCode;} public String getAuthorityDesignationTitle(){return authorityDesignationTitle;}
}
