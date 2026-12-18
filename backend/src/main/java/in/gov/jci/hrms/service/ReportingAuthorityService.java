package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.exception.*;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.*;

/** Explicit reporting mappings precede the default department/post hierarchy. */
@Service
@Transactional(readOnly=true)
public class ReportingAuthorityService {
    private final JdbcTemplate jdbc;
    private ExternalOfficerChargeEligibility chargeEligibility;
    @org.springframework.beans.factory.annotation.Autowired
    public void setChargeEligibility(ExternalOfficerChargeEligibility service) { this.chargeEligibility=service; }
    private final EmployeeRepository employees;
    private final PostMasterRepository posts;
    private final PostIncumbencyRepository incumbencies;
    private final FunctionalRoleMasterRepository roleMaster;
    private final EmployeeFunctionalRoleAssignmentRepository assignments;
    public ReportingAuthorityService(JdbcTemplate jdbc, EmployeeRepository employees, PostMasterRepository posts,
      PostIncumbencyRepository incumbencies, FunctionalRoleMasterRepository roleMaster, EmployeeFunctionalRoleAssignmentRepository assignments) {
        this.jdbc=jdbc; this.employees=employees; this.posts=posts; this.incumbencies=incumbencies;
        this.roleMaster=roleMaster; this.assignments=assignments;
    }
    public record Mapping(Long id,Long employeeId,String purpose,String authorityType,Long postId,UUID roleId,Long departmentId,Long officeId,
      LocalDate validFrom,LocalDate validTo,String orderReference) {}
    public record Request(@NotNull Long employeeId,String purpose,@NotBlank String authorityType,Long postId,UUID roleId,Long departmentId,Long officeId,
      @NotNull LocalDate validFrom,LocalDate validTo,@NotBlank @Size(max=150) String orderReference) {}
    public List<Mapping> list(Long employeeId) {
        return jdbc.query("SELECT * FROM employee_reporting_authorities WHERE (?::bigint IS NULL OR employee_id=?) ORDER BY valid_from DESC,id DESC",
          (rs,n)->new Mapping(rs.getLong("id"),rs.getLong("employee_id"),rs.getString("purpose"),rs.getString("authority_type"),
            rs.getObject("post_id",Long.class),rs.getObject("role_id",UUID.class),rs.getObject("department_id",Long.class),
            rs.getObject("office_id",Long.class),rs.getObject("valid_from",LocalDate.class),rs.getObject("valid_to",LocalDate.class),rs.getString("order_reference")),employeeId,employeeId);
    }
    @Transactional
    public Mapping create(Request r,String actor) {
        String purpose=r.purpose()==null?"REPORTING":r.purpose();
        if(!Set.of("REPORTING","TOUR_SANCTION").contains(purpose)) throw invalid("Unsupported reporting mapping purpose");
        if(r.validTo()!=null && r.validTo().isBefore(r.validFrom())) throw invalid("Reporting end must not precede commencement");
        jdbc.queryForObject("SELECT id FROM employees WHERE id=? AND deleted_at IS NULL FOR UPDATE",Long.class,r.employeeId());
        if("POST".equals(r.authorityType())) {
            if(r.postId()==null || r.roleId()!=null || r.departmentId()!=null || r.officeId()!=null || !posts.existsById(r.postId()))
                throw invalid("Select a valid reporting post without a functional-role scope");
        } else if("FUNCTIONAL_ROLE".equals(r.authorityType())) {
            if(r.roleId()==null) throw invalid("Select a reporting role");
            var role=roleMaster.findById(r.roleId()).orElseThrow(()->invalid("Reporting role not found"));
            if(r.postId()!=null || !role.isActive() || PostAuthorityRoleCodes.forRoleCode(role.getRoleCode()).isPresent())
                throw invalid("Select an active concurrent role; post-based authorities must use a reporting post");
        } else throw invalid("Reporting authority must be POST or FUNCTIONAL_ROLE");
        boolean overlap=list(r.employeeId()).stream().filter(m->m.purpose().equals(purpose)).anyMatch(m->(m.validTo()==null || !m.validTo().isBefore(r.validFrom()))
            && (r.validTo()==null || !r.validTo().isBefore(m.validFrom())));
        if(overlap) throw invalid("A reporting mapping already covers this period. End it before creating a replacement");
        Long id=jdbc.queryForObject("INSERT INTO employee_reporting_authorities(employee_id,purpose,authority_type,post_id,role_id,department_id,office_id,valid_from,valid_to,order_reference,created_by) VALUES(?,?,?,?,?,?,?,?,?,?,?) RETURNING id",
            Long.class,r.employeeId(),purpose,r.authorityType(),r.postId(),r.roleId(),r.departmentId(),r.officeId(),r.validFrom(),r.validTo(),r.orderReference(),actor);
        // A configured reporting link must resolve uniquely on its first effective date.
        Set<Long> visited=new HashSet<>(); Long cursor=r.employeeId();
        for(int depth=0;depth<20;depth++) {
            if(!visited.add(cursor)) throw invalid("Reporting mapping creates a cycle");
            var next=resolve(cursor,r.validFrom(),purpose); if(next.isEmpty()) break;
            cursor=next.get().employee().getId();
            if(depth==19) throw invalid("Reporting hierarchy exceeds 20 levels");
        }
        return list(r.employeeId()).stream().filter(m->m.id().equals(id)).findFirst().orElseThrow();
    }
    @Transactional
    public void end(Long id,LocalDate end,String actor) {
        if(end==null) throw invalid("Reporting mapping end date is required");
        var mapping=jdbc.queryForObject("SELECT employee_id FROM employee_reporting_authorities WHERE id=?",Long.class,id);
        jdbc.queryForObject("SELECT id FROM employees WHERE id=? FOR UPDATE",Long.class,mapping);
        int changed=jdbc.update("UPDATE employee_reporting_authorities SET valid_to=?,ended_by=?,ended_at=now() WHERE id=? AND valid_from<=?",end,actor,id,end);
        if(changed!=1) throw invalid("End date must not precede the reporting mapping's commencement");
    }
    public Optional<SupervisorResolutionService.SupervisorResolution> resolve(Long employeeId,LocalDate on) {
        return resolve(employeeId,on,"REPORTING");
    }
    public Optional<SupervisorResolutionService.SupervisorResolution> resolve(Long employeeId,LocalDate on,String purpose) {
        var mappings=list(employeeId).stream().filter(m->m.purpose().equals(purpose)).filter(m->!on.isBefore(m.validFrom()) && (m.validTo()==null || !on.isAfter(m.validTo()))).toList();
        if(mappings.isEmpty()) return Optional.empty();
        if(mappings.size()!=1) throw failure("REPORTING_AMBIGUOUS","Multiple reporting mappings cover this date");
        var m=mappings.getFirst(); PostMaster post=null; List<Employee> candidates;
        if("POST".equals(m.authorityType())) {
            post=posts.findById(m.postId()).orElseThrow(()->failure("REPORTING_POST_MISSING","Reporting post no longer exists"));
            var active=incumbencies.findByPostIdAsOf(m.postId(),on).stream().filter(a->eligible(a.getEmployee(),on)).toList();
            var substantive=active.stream().filter(a->a.getAssignmentType()==AssignmentType.SUBSTANTIVE).toList();
            candidates=(substantive.isEmpty()?active.stream().filter(a->a.getAssignmentType()==AssignmentType.ADDITIONAL_CHARGE || a.getAssignmentType()==AssignmentType.ACTING).toList():substantive)
                .stream().map(PostIncumbency::getEmployee).toList();
        } else {
            var role=roleMaster.findById(m.roleId()).orElseThrow(()->failure("REPORTING_ROLE_MISSING","Reporting role no longer exists"));
            var roleAssignments=assignments.findActiveByRoleCode(role.getRoleCode(),on);
            if(roleAssignments.isEmpty() && on.isBefore(ExternalOfficerService.today())) roleAssignments=assignments.findEffectiveByRoleCode(role.getRoleCode(),on);
            candidates=role.isActive()?roleAssignments.stream()
                .filter(a->eligible(a.getEmployee(),on))
                .filter(a->m.departmentId()==null || a.getDepartment()!=null && m.departmentId().equals(a.getDepartment().getId()))
                .filter(a->m.officeId()==null || a.getOffice()!=null && m.officeId().equals(a.getOffice().getId()))
                .map(EmployeeFunctionalRoleAssignment::getEmployee).toList():List.of();
        }
        Map<Long,Employee> unique=new LinkedHashMap<>(); candidates.forEach(e->unique.put(e.getId(),e));
        if(unique.isEmpty()) throw failure("REPORTING_NOT_CONFIGURED","No eligible holder is assigned to the configured reporting authority");
        if(unique.size()!=1 || ("POST".equals(m.authorityType()) && candidates.size()!=1))
            throw failure("REPORTING_AMBIGUOUS","More than one eligible reporting authority was found");
        Employee holder=unique.values().iterator().next();
        if(holder.getId().equals(employeeId)) throw failure("REPORTING_SELF_APPROVAL","An officer cannot be their own reporting authority");
        return Optional.of(new SupervisorResolutionService.SupervisorResolution(holder,post));
    }
    private boolean eligible(Employee e,LocalDate on) { return e.getStatus()==EmployeeStatus.ACTIVE && (chargeEligibility!=null?chargeEligibility.eligible(e,on):!e.isExternalOfficer() || e.hasActiveExternalCharge(on)); }
    private MasterDataValidationException invalid(String m) { return new MasterDataValidationException(m); }
    private PostAuthorityResolutionException failure(String c,String m) { return new PostAuthorityResolutionException(c,m); }
}
