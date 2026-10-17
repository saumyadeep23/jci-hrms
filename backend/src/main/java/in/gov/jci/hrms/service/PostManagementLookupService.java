package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.EmployeeLookupPurpose;
import in.gov.jci.hrms.dto.EmployeeLookupResponse;
import in.gov.jci.hrms.dto.PostLookupPurpose;
import in.gov.jci.hrms.dto.PostLookupResponse;
import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PostIncumbency;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeSpecification;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Server-side backing for the Post Management searchable selectors (employee code / business post).
 *
 * <p>The caller's permission is checked by {@code PostManagementLookupController} against the requested
 * purpose; this service applies the purpose's eligibility rules, caps the page size, and projects only the
 * narrow selector fields. It never returns a full Employee or Post Master record.
 */
@Service
@Transactional(readOnly = true)
public class PostManagementLookupService {

    static final int MAX_PAGE_SIZE = 20;
    static final int MIN_EMPLOYEE_QUERY_LENGTH = 2;
    static final String LIAISON_OFFICER_ROLE_CODE = "LIAISON_OFFICER";

    private final PostMasterRepository postMasterRepository;
    private final PostIncumbencyRepository incumbencyRepository;
    private final EmployeeRepository employeeRepository;

    public PostManagementLookupService(PostMasterRepository postMasterRepository,
                                       PostIncumbencyRepository incumbencyRepository,
                                       EmployeeRepository employeeRepository) {
        this.postMasterRepository = postMasterRepository;
        this.incumbencyRepository = incumbencyRepository;
        this.employeeRepository = employeeRepository;
    }

    public Page<PostLookupResponse> searchPosts(String q, PostLookupPurpose purpose,
                                                Long incumbentEmployeeId, int page, int size) {
        String text = q == null ? "" : q.trim().toLowerCase();
        String pattern = "%" + EmployeeSpecification.escapeLike(text) + "%";
        Page<PostMaster> posts = postMasterRepository.lookup(
                purpose.eligibleStatuses(), incumbentEmployeeId, pattern, text, pageable(page, size));

        Map<Long, PostIncumbency> incumbentByPost = posts.isEmpty() ? Map.of()
                : incumbencyRepository.findActiveSubstantiveByPostIds(
                                posts.getContent().stream().map(PostMaster::getId).toList())
                        .stream()
                        .collect(Collectors.toMap(pi -> pi.getPost().getId(), Function.identity(), (a, b) -> a));

        return posts.map(post -> PostLookupResponse.from(post, incumbentByPost.get(post.getId())));
    }

    public Page<EmployeeLookupResponse> searchEmployees(String q, EmployeeLookupPurpose purpose, int page, int size) {
        Pageable pageable = pageable(page, size);
        // A blank or one-character query would list the workforce; require a real search term.
        if (q == null || q.trim().length() < MIN_EMPLOYEE_QUERY_LENGTH) {
            return new PageImpl<>(List.of(), pageable, 0);
        }
        String roleCode = purpose == EmployeeLookupPurpose.LIAISON_OFFICER ? LIAISON_OFFICER_ROLE_CODE : null;
        Page<Employee> employees = employeeRepository.findAll(
                EmployeeSpecification.lookup(q, purpose.includeSeparated(), roleCode, LocalDate.now()), pageable);

        Map<Long, EmployeeLookupResponse.CurrentPost> currentPostByEmployee =
                purpose.includeCurrentPost() && !employees.isEmpty()
                        ? currentPosts(employees.getContent().stream().map(Employee::getId).toList())
                        : Map.of();

        return employees.map(e -> new EmployeeLookupResponse(
                e.getId(),
                e.getEmployeeCode(),
                e.getFullName(),
                e.getDesignation() != null ? e.getDesignation().getTitle() : null,
                currentPostByEmployee.get(e.getId())));
    }

    private Map<Long, EmployeeLookupResponse.CurrentPost> currentPosts(List<Long> employeeIds) {
        return incumbencyRepository.findActiveByEmployeeIds(employeeIds).stream()
                .filter(pi -> pi.getAssignmentType() == AssignmentType.SUBSTANTIVE)
                .collect(Collectors.toMap(
                        pi -> pi.getEmployee().getId(),
                        pi -> new EmployeeLookupResponse.CurrentPost(
                                pi.getPost().getId(), pi.getPost().getBusinessPostCode(), pi.getPost().getTitle()),
                        (a, b) -> a));
    }

    private static Pageable pageable(int page, int size) {
        return PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), MAX_PAGE_SIZE));
    }
}
