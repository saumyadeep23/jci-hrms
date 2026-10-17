package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.VacancyStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PostMasterRepository extends JpaRepository<PostMaster, Long> {

    Optional<PostMaster> findByPostCode(String postCode);

    Optional<PostMaster> findByPostNumber(String postNumber);

    Optional<PostMaster> findByBusinessPostCode(String businessPostCode);

    Optional<PostMaster> findByLegacyPostCode(String legacyPostCode);

    boolean existsByOperationalReportingPostIdOrAdministrativeReportingPostId(Long operationalReportingPostId,
                                                                               Long administrativeReportingPostId);

    long countByVacancyStatus(VacancyStatus vacancyStatus);

    /**
     * GET /api/v1/posts - each filter is applied only when non-null.
     * locationType is one of "HEAD_OFFICE" / "REGIONAL_OFFICE" / "DPC"
     * (PIMS_SPEC.md Section 2.A's "Location (HO vs. RO vs. DPC)" filter);
     * searchText matches post_code, title, post number, business/legacy code, department, designation or an
     * active incumbent's employee code/name, case-insensitively.
     */
    @Query("SELECT p FROM PostMaster p WHERE "
            + "(:departmentId IS NULL OR p.department.id = :departmentId) AND "
            + "(:designationId IS NULL OR p.designation.id = :designationId) AND "
            + "(:roId IS NULL OR p.regionalOffice.id = :roId) AND "
            + "(:dpcId IS NULL OR p.departmentalPurchaseCentre.id = :dpcId) AND "
            + "(:vacancyStatus IS NULL OR p.vacancyStatus = :vacancyStatus) AND "
            + "(:isBudgeted IS NULL OR p.budgeted = :isBudgeted) AND "
            + "(:locationType IS NULL "
            + "  OR (:locationType = 'DPC' AND p.departmentalPurchaseCentre IS NOT NULL) "
            + "  OR (:locationType = 'HEAD_OFFICE' AND p.departmentalPurchaseCentre IS NULL AND p.regionalOffice.officeType = in.gov.jci.hrms.entity.OfficeType.HEAD_OFFICE) "
            + "  OR (:locationType = 'REGIONAL_OFFICE' AND p.departmentalPurchaseCentre IS NULL AND p.regionalOffice IS NOT NULL AND p.regionalOffice.officeType <> in.gov.jci.hrms.entity.OfficeType.HEAD_OFFICE)"
            + ") AND "
            + "(:searchText IS NULL OR LOWER(p.postCode) LIKE :searchText OR LOWER(p.title) LIKE :searchText "
            + "OR LOWER(COALESCE(p.postNumber,'')) LIKE :searchText "
            + "OR LOWER(COALESCE(p.businessPostCode,'')) LIKE :searchText "
            + "OR LOWER(COALESCE(p.legacyPostCode,'')) LIKE :searchText "
            + "OR LOWER(p.department.name) LIKE :searchText OR LOWER(p.designation.title) LIKE :searchText "
            + "OR EXISTS (SELECT 1 FROM PostIncumbency ip WHERE ip.post = p AND ip.active = true AND ip.deletedAt IS NULL "
            + "AND (LOWER(ip.employee.employeeCode) LIKE :searchText OR LOWER(ip.employee.fullName) LIKE :searchText)))")
    Page<PostMaster> search(@Param("departmentId") Long departmentId, @Param("designationId") Long designationId,
                             @Param("roId") Long roId, @Param("dpcId") Long dpcId,
                             @Param("vacancyStatus") VacancyStatus vacancyStatus,
                             @Param("isBudgeted") Boolean isBudgeted,
                             @Param("locationType") String locationType,
                             @Param("searchText") String searchText,
                             Pageable pageable);

    /**
     * Post Management business selector (GET /api/v1/post-management/lookups/posts). {@code statuses} is the
     * purpose's eligibility list (never empty); {@code q} is an already-escaped LIKE pattern ("%" when the box
     * is blank; escape character '!'); {@code exact} is the raw lower-cased text, used only to rank an exact
     * code hit first. Matches post number, business code, legacy code, internal post code, title, department,
     * designation and the active incumbents' employee code/name. {@code incumbentEmployeeId} (nullable) narrows
     * to seats that employee holds substantively.
     */
    String LOOKUP_WHERE = "WHERE p.vacancyStatus IN :statuses AND "
            + "(:incumbentEmployeeId IS NULL OR EXISTS (SELECT 1 FROM PostIncumbency sp WHERE sp.post = p AND sp.active = true "
            + "AND sp.deletedAt IS NULL AND sp.assignmentType = in.gov.jci.hrms.entity.AssignmentType.SUBSTANTIVE "
            + "AND sp.employee.id = :incumbentEmployeeId)) AND ("
            + "LOWER(COALESCE(p.postNumber,'')) LIKE :q ESCAPE '!' "
            + "OR LOWER(COALESCE(p.businessPostCode,'')) LIKE :q ESCAPE '!' "
            + "OR LOWER(COALESCE(p.legacyPostCode,'')) LIKE :q ESCAPE '!' "
            + "OR LOWER(p.postCode) LIKE :q ESCAPE '!' "
            + "OR LOWER(p.title) LIKE :q ESCAPE '!' "
            + "OR LOWER(p.department.name) LIKE :q ESCAPE '!' "
            + "OR LOWER(p.designation.title) LIKE :q ESCAPE '!' "
            + "OR EXISTS (SELECT 1 FROM PostIncumbency ip WHERE ip.post = p AND ip.active = true AND ip.deletedAt IS NULL "
            + "AND (LOWER(ip.employee.employeeCode) LIKE :q ESCAPE '!' OR LOWER(ip.employee.fullName) LIKE :q ESCAPE '!')))";

    @Query(value = "SELECT p FROM PostMaster p " + LOOKUP_WHERE
            + " ORDER BY CASE WHEN LOWER(COALESCE(p.businessPostCode,'')) = :exact "
            + "OR LOWER(COALESCE(p.postNumber,'')) = :exact "
            + "OR LOWER(COALESCE(p.legacyPostCode,'')) = :exact THEN 0 ELSE 1 END, p.businessPostCode, p.id",
            countQuery = "SELECT COUNT(p) FROM PostMaster p " + LOOKUP_WHERE)
    Page<PostMaster> lookup(@Param("statuses") java.util.List<VacancyStatus> statuses,
                             @Param("incumbentEmployeeId") Long incumbentEmployeeId,
                             @Param("q") String q,
                             @Param("exact") String exact,
                             Pageable pageable);

    /** GET /api/v1/posts/vacant - budgeted, vacant posts eligible for a new REGULAR assignment. */
    Page<PostMaster> findByVacancyStatusAndBudgetedTrue(VacancyStatus vacancyStatus, Pageable pageable);

    /**
     * GET /api/v1/posts/available-for-assignment - the Edit Employee "Vacant
     * Sanctioned Post" picker: budgeted VACANT posts, plus (so the picker can
     * still show/re-select) whichever post(s) the employee already holds
     * (currentPostIds), optionally narrowed by department/designation.
     * currentPostIds must never be passed empty - callers substitute a
     * sentinel (e.g. List.of(-1L)) since an empty JPQL IN-list is unsafe to
     * rely on across Hibernate versions.
     */
    @Query("SELECT p FROM PostMaster p WHERE "
            + "((p.vacancyStatus = in.gov.jci.hrms.entity.VacancyStatus.VACANT AND p.budgeted = true) OR p.id IN :currentPostIds) AND "
            + "(:departmentId IS NULL OR p.department.id = :departmentId) AND "
            + "(:designationId IS NULL OR p.designation.id = :designationId)")
    Page<PostMaster> findAvailableForAssignment(@Param("departmentId") Long departmentId,
                                                 @Param("designationId") Long designationId,
                                                 @Param("currentPostIds") java.util.List<Long> currentPostIds,
                                                 Pageable pageable);

    /** DoaResolverService's override-routing keyword lookup (e.g. "Managing Director", "Chief Vigilance Officer") - see its javadoc for why this is a best-effort title match, not a structured role lookup. */
    java.util.List<PostMaster> findByTitleContainingIgnoreCase(String titleFragment);

    /**
     * Hierarchy diagnostics: load all non-deleted posts with their three direct hierarchy
     * parents joined in a single query to avoid N+1.  The @SQLRestriction on PostMaster applies
     * to each joined alias so soft-deleted parents appear as NULL (correct — hierarchy is broken).
     */
    @Query("SELECT p FROM PostMaster p "
            + "LEFT JOIN FETCH p.operationalReportingPost "
            + "LEFT JOIN FETCH p.administrativeReportingPost "
            + "LEFT JOIN FETCH p.acceptingAuthorityPost")
    java.util.List<PostMaster> findAllForDiagnostics();

    /** Preview service: direct operational-reporting children of a given post (for impact preview). */
    java.util.List<PostMaster> findByOperationalReportingPost_IdAndActiveTrue(Long parentPostId);

    @Query("SELECT p FROM PostMaster p LEFT JOIN FETCH p.department LEFT JOIN FETCH p.designation LEFT JOIN FETCH p.regionalOffice WHERE p.id = :id")
    Optional<PostMaster> findByIdWithAssociations(@Param("id") Long id);

    /**
     * JoiningReportService's movement-to-post resolution: EmployeeMovementRecord itself carries no
     * postId (Movement Orders and the Post Incumbency ledger are otherwise two independent subsystems -
     * the Edit Employee "Vacant Sanctioned Post" picker is the only other place a post gets linked to an
     * employee today), so a joining's destination (department/designation/regionalOffice) is matched
     * against this table instead. Returns whatever matches, including zero or more than one - the
     * caller only acts when exactly one sanctioned post exists for that combination.
     */
    java.util.List<PostMaster> findByDepartment_IdAndDesignation_IdAndRegionalOffice_Id(Long departmentId, Long designationId, Long regionalOfficeId);

    /** Release 5 reconciliation queue: active posts with no effective sanctioned-group link on the business date. */
    @Query("""
            select p from PostMaster p where p.active = true
              and not exists (select 1 from PostScaleGroupAssignment a where a.post = p
                  and a.effectiveDate <= :on
                  and (a.effectiveEndDate is null or a.effectiveEndDate >= :on))
            order by p.department.name, p.designation.title, p.businessPostCode
            """)
    Page<PostMaster> findActiveUnmappedOn(@Param("on") java.time.LocalDate on, Pageable pageable);
}
