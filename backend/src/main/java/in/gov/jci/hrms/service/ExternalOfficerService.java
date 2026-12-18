package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.security.onboarding.OfficialEmailValidator;
import in.gov.jci.hrms.security.auth.AuthSessionService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;

@Service
@Transactional(readOnly=true)
public class ExternalOfficerService {
    private final EmployeeRepository employees;
    private final DepartmentRepository departments;
    private final DesignationRepository designations;
    private final RegionalOfficeRepository offices;
    private final EmployeeEmploymentCategoryRepository categories;
    private final EmployeeBankAccountRepository banks;
    private final GradeScaleMasterRepository scales;
    private final PostIncumbencyService posts;
    private final FunctionalRoleAssignmentService roles;
    private final ApplicationUserRepository users;
    private final UserRoleAssignmentRepository access;
    private final AuthSessionService sessions;
    private final JdbcTemplate jdbc;
    private final in.gov.jci.hrms.audit.AuditLogRecorder audit;

    public ExternalOfficerService(EmployeeRepository employees, DepartmentRepository departments, DesignationRepository designations,
      RegionalOfficeRepository offices, EmployeeEmploymentCategoryRepository categories, EmployeeBankAccountRepository banks,
      GradeScaleMasterRepository scales, PostIncumbencyService posts, FunctionalRoleAssignmentService roles,
      ApplicationUserRepository users, UserRoleAssignmentRepository access, AuthSessionService sessions, JdbcTemplate jdbc,in.gov.jci.hrms.audit.AuditLogRecorder audit) {
        this.employees=employees; this.departments=departments; this.designations=designations; this.offices=offices;
        this.categories=categories; this.banks=banks; this.scales=scales; this.posts=posts; this.roles=roles;
        this.users=users; this.access=access; this.sessions=sessions; this.jdbc=jdbc; this.audit=audit;
    }

    public record View(Long employeeId, String employeeCode, String employeeName, String parentOrganisation,
      String parentDesignation, String officialEmail, String orderReference, LocalDate chargeFrom, LocalDate chargeTo,
      LocalDate reimbursementUntil, String tadaScaleCode, boolean activeCharge, boolean chargeClosed) {}

    public List<View> list() { return employees.findByExternalOfficerTrue().stream().map(this::view).toList(); }

    @Transactional
    public View create(ExternalOfficerRequest r, String actor) {
        if (r.chargeTo()!=null && r.chargeTo().isBefore(r.chargeFrom())) throw invalid("Charge end must not precede commencement");
        boolean jci = OfficialEmailValidator.validate(r.officialEmail()) == OfficialEmailValidator.Result.VALID;
        if (!jci && (!r.parentEmailVerified() || !in.gov.jci.hrms.security.onboarding.OnboardingEmailPolicy.validParentOfficial(r.officialEmail())))
            throw invalid("A verified parent-organisation official email is required; personal email services do not qualify");
        if ((r.postId()==null)==(r.functionalRoleId()==null)) throw invalid("Select either a post or a functional role for the charge");
        var scale = scales.findByScaleCode(r.tadaScaleCode()).orElseThrow(() -> invalid("Select a valid TA/DA entitlement scale"));
        if(!scale.isActive()) throw invalid("TA/DA entitlement scale must be active");
        if (employees.findByPersonalEmail(r.officialEmail().trim().toLowerCase(Locale.ROOT)).isPresent())
            throw invalid("This officer's email already exists. Reuse the existing personnel record");
        String code = jdbc.queryForObject("SELECT 'EXT-' || lpad(n,greatest(4,length(n)),'0') FROM (SELECT nextval('external_officer_code_seq')::text n) x",String.class);
        Employee e = new Employee(code,r.salutation(),r.firstName().trim(),r.lastName(),r.gender(),r.dateOfBirth(),
            r.maritalStatus(),r.panNumber(),null,r.officialEmail().trim().toLowerCase(Locale.ROOT),r.phone(),r.chargeFrom(),
            departments.findById(r.departmentId()).orElseThrow(() -> invalid("Department not found")),
            designations.findById(r.designationId()).orElseThrow(() -> invalid("Designation not found")));
        e.setOfficialEmail(r.officialEmail().trim().toLowerCase(Locale.ROOT));
        e.setRegionalOffice(offices.findById(r.officeId()).orElseThrow(() -> invalid("JCI office not found")));
        e.configureExternalOfficer(r.parentOrganisation(),r.parentDesignation(),r.orderReference(),r.orderDocument(),
            r.chargeFrom(),r.chargeTo(),scale.getScaleCode(),jci?null:e.getOfficialEmail(),actor);
        e=employees.saveAndFlush(e);
        categories.save(new EmployeeEmploymentCategory(e,EmploymentCategory.EXTERNAL_OFFICER));
        EmployeeBankAccount bank = new EmployeeBankAccount(e,r.bankName(),r.bankBranch(),r.bankAccountNumber(),r.bankIfsc());
        bank.setAccountType(BankAccountType.SAVINGS);
        bank.setCancelledChequeS3Key(r.bankDocument()); bank.setVerifiedBy(actor); bank.setVerifiedAt(Instant.now());
        banks.save(bank);
        recordTenure(e,actor,r.orderDate());
        if (r.postId()!=null) posts.create(new PostIncumbencyRequest(r.postId(),e.getId(),AssignmentType.ADDITIONAL_CHARGE,r.chargeFrom(),r.chargeTo(),r.orderReference()));
        else roles.create(new FunctionalRoleAssignmentRequest(r.functionalRoleId(),e.getId(),null,null,null,
            r.orderReference(),r.orderDate(),r.chargeFrom(),r.chargeTo(),false));
        return view(e);
    }

    public record Closure(LocalDate endDate, LocalDate reimbursementUntil) {}
    public record Renewal(@jakarta.validation.constraints.NotNull LocalDate chargeFrom,LocalDate chargeTo,
      @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=100) String orderReference,
      @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=500) String orderDocument,
      @jakarta.validation.constraints.NotNull LocalDate orderDate,
      @jakarta.validation.constraints.NotBlank String tadaScaleCode,Long postId,UUID functionalRoleId) {}

    @Transactional
    public View renew(Long id,Renewal r,String actor) {
        Employee e=employees.findById(id).orElseThrow(()->new EmployeeNotFoundException(id));
        if(!e.isExternalOfficer() || !e.isExternalChargeClosed()) throw invalid("Close the previous charge before recording a new tenure");
        if(!r.chargeFrom().isAfter(e.getExternalChargeTo()) || (r.chargeTo()!=null && r.chargeTo().isBefore(r.chargeFrom()))) throw invalid("New tenure must follow the previous charge without overlap");
        if((r.postId()==null)==(r.functionalRoleId()==null)) throw invalid("Select one post or functional role");
        var scale=scales.findByScaleCode(r.tadaScaleCode()).orElseThrow(()->invalid("TA/DA scale not found"));
        if(!scale.isActive()) throw invalid("TA/DA scale is inactive");
        e.configureExternalOfficer(e.getParentOrganisation(),e.getParentDesignation(),r.orderReference(),r.orderDocument(),
            r.chargeFrom(),r.chargeTo(),r.tadaScaleCode(),e.isVerifiedExternalOfficialEmail(e.getOfficialEmail())?e.getOfficialEmail():null,actor);
        e=employees.saveAndFlush(e); recordTenure(e,actor,r.orderDate());
        if(r.postId()!=null) posts.create(new PostIncumbencyRequest(r.postId(),id,AssignmentType.ADDITIONAL_CHARGE,r.chargeFrom(),r.chargeTo(),r.orderReference()));
        else roles.create(new FunctionalRoleAssignmentRequest(r.functionalRoleId(),id,null,null,null,r.orderReference(),r.orderDate(),r.chargeFrom(),r.chargeTo(),false));
        return view(e);
    }
    private void recordTenure(Employee e,String actor,LocalDate orderDate) {
        jdbc.update("INSERT INTO external_officer_tenures(employee_id,charge_from,charge_to,order_reference,order_document,tada_scale_code,created_by,order_date) VALUES(?,?,?,?,?,?,?,?)",
            e.getId(),e.getExternalChargeFrom(),e.getExternalChargeTo(),e.getExternalOrderReference(),e.getExternalOrderDocument(),e.getExternalTadaScaleCode(),actor,orderDate);
    }

    @Transactional
    public View close(Long id, Closure r, String actor) {
        Employee e=employees.findById(id).orElseThrow(() -> new EmployeeNotFoundException(id));
        if (!e.isExternalOfficer()) throw invalid("This is not an external-officer record");
        if(e.isExternalChargeClosed() && !Objects.equals(r.endDate(),e.getExternalChargeTo()))
            throw invalid("A closed appointment's relinquishment date cannot be changed; only reimbursement access may be updated");
        if (r.endDate()==null || r.endDate().isBefore(e.getExternalChargeFrom()) || r.endDate().isAfter(today()))
            throw invalid("Relinquishment date must be between charge commencement and today");
        if (r.reimbursementUntil()!=null && r.reimbursementUntil().isBefore(r.endDate()))
            throw invalid("Reimbursement access cannot end before relinquishment");
        e.endExternalCharge(r.endDate(),r.reimbursementUntil());
        endAuthority(e,actor);
        return view(e);
    }

    /** Called in a separate transaction by the scheduler; role removal and session invalidation are atomic. */
    @Transactional
    public void expireCharges() {
        for (Employee e: employees.findByExternalOfficerTrue()) if(!e.isExternalChargeClosed() && e.getExternalChargeTo()!=null && e.getExternalChargeTo().isBefore(today())) {
            e.endExternalCharge(e.getExternalChargeTo(),e.getExternalReimbursementUntil());
            endAuthority(e,"EXTERNAL_CHARGE_EXPIRY");
        }
    }

    private void endAuthority(Employee e,String actor) {
        jdbc.update("UPDATE external_officer_tenures SET charge_to=?,closed_at=now(),closed_by=? WHERE employee_id=? AND closed_at IS NULL",e.getExternalChargeTo(),actor,e.getId());
        jdbc.update("UPDATE post_incumbency SET end_date=CASE WHEN end_date IS NULL OR end_date>? THEN ? ELSE end_date END,is_active=false WHERE employee_id=? AND start_date<=? AND is_active=true",
            e.getExternalChargeTo(),e.getExternalChargeTo(),e.getId(),e.getExternalChargeTo());
        jdbc.update("UPDATE employee_functional_role_assignment SET valid_to=CASE WHEN valid_to IS NULL OR valid_to>? THEN ? ELSE valid_to END,is_active=false WHERE employee_id=? AND valid_from<=? AND is_active=true",
            e.getExternalChargeTo(),e.getExternalChargeTo(),e.getId(),e.getExternalChargeTo());
        users.findByEmployee_Id(e.getId()).ifPresent(user -> {
            user.invalidateTokensIssuedBefore(Instant.now());
            Long actingUser=users.findByUsername(actor).map(ApplicationUser::getId).orElse(null);
            for(var a:access.findByUser_IdAndRevokedAtIsNull(user.getId())) if(!"USER".equals(a.getRoleCode())) {
                a.revoke(actingUser,"External charge ended");
                audit.recordAs(actor,"UserRoleAssignment",a.getId(),AuditAction.UPDATE,null,Map.of("event","ROLE_REVOKED","reason","EXTERNAL_CHARGE_ENDED","employeeId",e.getId(),"roleCode",a.getRoleCode()));
            }
            sessions.revokeActiveSession(user.getId(),actor,"EXTERNAL_CHARGE_ENDED");
        });
    }

    private View view(Employee e) { return new View(e.getId(),e.getEmployeeCode(),e.getFullName(),e.getParentOrganisation(),e.getParentDesignation(),
        e.getOfficialEmail(),e.getExternalOrderReference(),e.getExternalChargeFrom(),e.getExternalChargeTo(),e.getExternalReimbursementUntil(),e.getExternalTadaScaleCode(),e.hasActiveExternalCharge(today()),e.isExternalChargeClosed()); }
    public static LocalDate today() { return LocalDate.now(ZoneId.of("Asia/Kolkata")); }
    private MasterDataValidationException invalid(String message) { return new MasterDataValidationException(message); }
}
