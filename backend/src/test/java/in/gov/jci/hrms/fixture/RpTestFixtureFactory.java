package in.gov.jci.hrms.fixture;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.service.SeniorityCandidateDTO;
import in.gov.jci.hrms.service.TestSeniorityAdapter;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;

/** Synthetic repository-backed Release 08 data; it runs only with the disposable test datasource. */
@Component
public class RpTestFixtureFactory {
  private static final AtomicInteger SEQ = new AtomicInteger(810000);
  private final DepartmentRepository departments; private final DesignationRepository designations; private final EmployeeRepository employees; private final PostMasterRepository posts; private final PostScaleGroupAssignmentRepository assignments; private final SanctionedScaleGroupRepository groups; private final ApplicationUserRepository users; private final UserRoleAssignmentRepository grants; private final TestSeniorityAdapter seniority;
  public RpTestFixtureFactory(DepartmentRepository departments, DesignationRepository designations, EmployeeRepository employees, PostMasterRepository posts, PostScaleGroupAssignmentRepository assignments, SanctionedScaleGroupRepository groups, ApplicationUserRepository users, UserRoleAssignmentRepository grants, TestSeniorityAdapter seniority) { this.departments=departments;this.designations=designations;this.employees=employees;this.posts=posts;this.assignments=assignments;this.groups=groups;this.users=users;this.grants=grants;this.seniority=seniority; }
  public Fixture create(int vacancies) {
    int n=SEQ.incrementAndGet(); Department d=departments.save(new Department("RP"+n,"RP test "+n)); Designation des=designations.save(new Designation("RP officer "+n)); SanctionedScaleGroup g=groups.save(new SanctionedScaleGroup("RPG"+n,"RP group "+n,Cadre.EXECUTIVE,d,null,null,vacancies,LocalDate.of(2025,1,1),"TEST","fixture"));
    List<PostMaster> seats=new ArrayList<>(); for(int i=0;i<vacancies;i++){ PostMaster p=new PostMaster("RP-P"+n+"-"+i,"RP seat",d,des,true);p.setVacancyStatus(VacancyStatus.VACANT);seats.add(posts.save(p));assignments.save(new PostScaleGroupAssignment(p,g,LocalDate.of(2025,1,1),"fixture",null)); }
    List<Employee> candidates=new ArrayList<>(); for(int i=0;i<Math.max(5,vacancies*3);i++) { Employee employee=new Employee("RP-E"+n+"-"+i,"RP","Candidate"+i,"rp"+n+"-"+i+"@example.test",LocalDate.of(2015,1,1),d,des); employee.setCpfAcNo("RP"+n+"CPF"+i); employee.setPanNumber(String.format("RPAAX%04dZ", Math.floorMod(n * 10 + i, 10000))); candidates.add(employees.save(employee)); }
    UUID version=UUID.randomUUID(); seniority.register(version, candidates.stream().map(e -> new SeniorityCandidateDTO(e.getId(),e.getEmployeeCode(),e.getFullName(),candidates.indexOf(e)+1,"ELIGIBLE",LocalDate.of(2015,1,1))).toList());
    Employee maker=candidates.get(0), recorder=candidates.get(1), approver=candidates.get(2), viewer=candidates.get(3); grant(maker,"HR_MAKER_PERS",n);grant(recorder,"HR_ADMIN_PERS",n);grant(approver,"HR_ADMIN",n);grant(viewer,"AUDITOR",n);
    return new Fixture(seats,candidates,maker,recorder,approver,viewer,version);
  }
  private void grant(Employee e,String role,int n){ ApplicationUser u=users.save(new ApplicationUser(e,"rp-user-"+n+"-"+e.getId()));grants.save(new UserRoleAssignment(u,role,ScopeType.ALL_JCI,null,null)); }
  public record Fixture(List<PostMaster> seats,List<Employee> candidates,Employee maker,Employee recorder,Employee approver,Employee viewer,UUID seniorityVersion) {}
}
