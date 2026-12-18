package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LeaveSanctionRoutePreview;
import in.gov.jci.hrms.dto.LeaveSanctionRuleResponse;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.LeaveRouteConfigurationException;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.Clock;
import java.time.ZoneId;
import java.util.*;

/** DB-driven sanction authority resolution; deliberately separate from Leave eligibility. */
@Service
@Transactional(readOnly=true)
public class LeaveSanctionAuthorityResolver {
    private Clock routingClock = Clock.system(ZoneId.of("Asia/Kolkata"));
    private static final int MAX_ROUTE_DEPTH=25;
    private static final String CVO="CHIEF_VIGILANCE_OFFICER";
    private static final Set<String> VO_CODES=Set.of("VIGILANCE_OFFICER","VO");
    private final EmployeeRepository employees; private final PostIncumbencyRepository incumbencies;
    private final EmployeeFunctionalRoleAssignmentRepository roles;
    private final FunctionalRoleMasterRepository functionalRoles;
    private final LeaveAuthorityPostAssignmentRepository authorityPosts;
    private final LeaveSanctionRuleRepository rules;
    private final LeaveApplicationRouteStepRepository steps;
    private final PostAuthorityResolver postAuthorityResolver;
    private ReportingAuthorityService reportingAuthorities;
    private ExternalOfficerChargeEligibility chargeEligibility;
    @org.springframework.beans.factory.annotation.Autowired
    public void setChargeEligibility(ExternalOfficerChargeEligibility service) { this.chargeEligibility=service; }
    @org.springframework.beans.factory.annotation.Autowired
    public void setReportingAuthorities(ReportingAuthorityService service) { this.reportingAuthorities=service; }
    private Optional<SupervisorResolutionService.SupervisorResolution> reporting(Long employeeId,LocalDate date) {
        return reportingAuthorities==null?Optional.empty():reportingAuthorities.resolve(employeeId,date);
    }
    public LeaveSanctionAuthorityResolver(EmployeeRepository e,PostIncumbencyRepository p,EmployeeFunctionalRoleAssignmentRepository f,
            FunctionalRoleMasterRepository functionalRoles,LeaveAuthorityPostAssignmentRepository authorityPosts,
            LeaveSanctionRuleRepository r,LeaveApplicationRouteStepRepository s,PostAuthorityResolver postAuthorityResolver){employees=e;incumbencies=p;roles=f;
        this.functionalRoles=functionalRoles;this.authorityPosts=authorityPosts;rules=r;steps=s;this.postAuthorityResolver=postAuthorityResolver;}

    public record RouteNode(Employee employee,PostMaster post,String type){}
    /** dpcId is non-null only when the posting is DPC-sourced (category "FIELD" via a DPC, not a plain Regional Office) - the scope PostAuthorityResolver needs for DPC_MANAGER. */
    public record Posting(RegionalOffice controllingOffice,String code,String name,String category,Long dpcId){}
    public record Authority(Employee employee,PostMaster post,FunctionalRoleMaster role,String resolutionType){}
    public record Resolution(Employee applicant,PostMaster applicantPost,Posting posting,
            LeaveSanctionRule rule,Authority authority,List<String> functionalRouting,List<RouteNode> route){
        public RegionalOffice controllingOffice(){return posting.controllingOffice();}
        public Employee sanctionAuthority(){return authority.employee();}
        public FunctionalRoleMaster authorityRole(){return authority.role();}
    }

    public Resolution resolve(Long employeeId,LocalDate businessDate){return resolve(employeeId,businessDate,null);}

    /** @param authorityRoleOverride a category-specific competent authority defined by the leave policy (e.g. MANAGING_DIRECTOR for Extraordinary Leave, HOD for Sabbatical) - resolved through the same DB architecture, never a person. */
    public Resolution resolve(Long employeeId,LocalDate businessDate,String authorityRoleOverride){
        Employee applicant=employees.findById(employeeId).orElseThrow(()->new EmployeeNotFoundException(employeeId));
        if(applicant.getStatus()!=EmployeeStatus.ACTIVE)fail("NO_SANCTIONED_POST","Employee is not active.","SANCTIONED_POST");
        PostMaster applicantPost=currentPost(employeeId,businessDate);
        Posting posting=currentPosting(applicantPost);
        if(applicantPost.getDesignation()==null)fail("DESIGNATION_NOT_RESOLVED","Current sanctioned post has no designation.","DESIGNATION");
        GradeScaleMaster scale=applicantPost.getDesignation().getGradeScale();
        if(scale==null||!scale.isActive())fail("DESIGNATION_SCALE_NOT_CONFIGURED","Current designation has no active grade/scale.","DESIGNATION_SCALE");
        if(applicantPost.getDepartment()==null)fail("DEPARTMENT_NOT_RESOLVED","Current sanctioned post has no department.","DEPARTMENT");
        Integer level=scale.getHierarchyLevel();
        Set<UUID> applicantRoles=new HashSet<>();
        roles.findActiveByEmployeeId(employeeId,businessDate).forEach(a->applicantRoles.add(a.getRole().getId()));
        List<LeaveSanctionRule> matches=rules.findEffective(businessDate).stream().filter(r->r.getOfficeCategory().equals(posting.category()))
                .filter(r->r.getDepartment()==null||r.getDepartment().getId().equals(applicantPost.getDepartment().getId()))
                .filter(r->r.getApplicantFunctionalRole()==null||applicantRoles.contains(r.getApplicantFunctionalRole().getId()))
                .filter(r->r.getDesignationLevelFrom()==null||level>=r.getDesignationLevelFrom())
                .filter(r->r.getDesignationLevelTo()==null||level<=r.getDesignationLevelTo()).toList();
        if(matches.isEmpty())fail("SANCTION_POLICY_NOT_CONFIGURED","No effective rule matches current posting, scale and department.","SANCTION_RULE");
        int top=matches.stream().mapToInt(LeaveSanctionRule::getPriority).max().orElseThrow();
        List<LeaveSanctionRule> winners=matches.stream().filter(r->r.getPriority()==top).toList();
        if(winners.size()!=1)fail("LEAVE_SANCTION_RULE_AMBIGUOUS","More than one highest-priority rule matches.","SANCTION_RULE");
        LeaveSanctionRule rule=winners.get(0);
        FunctionalRoleMaster authorityRole=rule.getSanctionFunctionalRole();
        if ("POST_STRUCTURE".equals(rule.getRoutingMode()) && authorityRoleOverride == null) {
            return resolvePostStructure(applicant, applicantPost, posting, rule, businessDate);
        }
        List<String> functionalRouting=new ArrayList<>();
        Employee firstReporter=reporting(employeeId,businessDate).map(SupervisorResolutionService.SupervisorResolution::employee)
                .orElseGet(()->firstReportingOfficer(applicantPost,businessDate));
        boolean reporterIsVo=authorityRoleOverride==null&&roles.findActiveByEmployeeId(firstReporter.getId(),businessDate).stream()
                .anyMatch(a->VO_CODES.contains(a.getRole().getRoleCode()));
        if(authorityRoleOverride!=null){authorityRole=functionalRoles.findByRoleCode(authorityRoleOverride)
                .orElseThrow(()->new LeaveRouteConfigurationException("FUNCTIONAL_CHARGE_NOT_ASSIGNED","Leave-policy authority role "+authorityRoleOverride+" is not in the role catalogue.","LEAVE_POLICY_AUTHORITY"));
            functionalRouting.add("Leave policy names "+authorityRole.getRoleName()+" as the competent authority for this category.");}
        if(reporterIsVo){authorityRole=functionalRoles.findByRoleCode(CVO)
                .orElseThrow(()->new LeaveRouteConfigurationException("FUNCTIONAL_CHARGE_NOT_ASSIGNED","CVO role catalogue entry is unavailable.","FUNCTIONAL_CHARGE"));
            functionalRouting.add("Reporting officer holds VO charge; final authority resolves through CVO charge.");}
        String effectiveScope=authorityRoleOverride!=null?"ORGANISATION":rule.getAuthorityScopeMode();
        Authority authority=resolveAuthority(authorityRole,effectiveScope,applicantPost,posting,businessDate);
        if(authority.employee().getId().equals(employeeId))fail("SELF_SANCTION_NOT_ALLOWED","Applicant resolves as own sanctioning authority.","REPORTING_HIERARCHY");
        List<RouteNode> route=buildRoute(applicant,applicantPost,authority.employee(),businessDate);
        return new Resolution(applicant,applicantPost,posting,rule,authority,List.copyOf(functionalRouting),route);
    }

    private Resolution resolvePostStructure(Employee applicant, PostMaster applicantPost, Posting posting,
                                            LeaveSanctionRule rule, LocalDate date) {
        PostMaster acceptingPost = applicantPost.getAcceptingAuthorityPost();
        if (acceptingPost == null) {
            fail("ACCEPTING_AUTHORITY_POST_NOT_CONFIGURED", "Applicant POST has no accepting authority configured.", "REPORTING_HIERARCHY");
        }
        var explicitReporter=reporting(applicant.getId(),date);
        if (applicantPost.getOperationalReportingPost() == null && explicitReporter.isEmpty()) {
            fail("REPORTING_POST_NOT_RESOLVED", "Applicant POST has no operational reporting post.", "REPORTING_HIERARCHY");
        }
        PostMaster sanctionPost = "HO_BELOW_E3_POST_SANCTION".equals(rule.getRuleCode())
                ? headOfficeSanctionPost(applicantPost, acceptingPost, posting, date) : acceptingPost;
        // Preserve the configured reporting stages and include each officer once.
        LinkedHashMap<Long, RouteNode> route = new LinkedHashMap<>();
        PostMaster[] stages = {applicantPost.getOperationalReportingPost(),
                applicantPost.getAdministrativeReportingPost(), acceptingPost};
        if (!sanctionPost.getId().equals(acceptingPost.getId())) {
            stages = Arrays.copyOf(stages, stages.length + 1);
            stages[stages.length - 1] = sanctionPost;
        }
        for (int stage = 0; stage < stages.length; stage++) {
            if(stage==0 && explicitReporter.isPresent()) {
                var reporter=explicitReporter.get();
                if(reporter.employee().getId().equals(applicant.getId())) fail("SELF_SANCTION_NOT_ALLOWED","Applicant is their own reporting authority.","REPORTING_HIERARCHY");
                route.put(reporter.employee().getId(),new RouteNode(reporter.employee(),reporter.post(),"REPORTING_AUTHORITY"));
                continue;
            }
            PostMaster post = stages[stage];
            boolean finalStage = stage == stages.length - 1;
            if (post == null || (!finalStage && post.getId().equals(sanctionPost.getId()))) continue;
            if (!post.isActive()) {
                fail("REPORTING_POST_NOT_RESOLVED", "Configured reporting or accepting POST is inactive.", "REPORTING_HIERARCHY");
            }
            if (post.getId().equals(applicantPost.getId())) {
                fail("SELF_SANCTION_NOT_ALLOWED", "Applicant POST is configured as its own reporting or accepting authority.", "REPORTING_HIERARCHY");
            }
            Employee officer = currentIncumbent(post, date);
            if (officer.getId().equals(applicant.getId())) {
                fail("SELF_SANCTION_NOT_ALLOWED", "Applicant holds a configured reporting or accepting authority POST.", "REPORTING_HIERARCHY");
            }
            if (finalStage) route.remove(officer.getId());
            route.putIfAbsent(officer.getId(), new RouteNode(officer, post,
                    finalStage ? "SANCTIONING_AUTHORITY" : "REPORTING_AUTHORITY"));
        }
        List<RouteNode> nodes = List.copyOf(route.values());
        Employee acceptingOfficer = nodes.get(nodes.size() - 1).employee();
        return new Resolution(applicant, applicantPost, posting, rule,
                new Authority(acceptingOfficer, sanctionPost, rule.getSanctionFunctionalRole(), "POST_ACCEPTING_AUTHORITY"),
                List.of(sanctionPost.getId().equals(acceptingPost.getId())
                        ? "Route follows the applicant POST through reporting to its accepting authority."
                        : "Route follows the applicant POST through reporting and accepting authority to the required sanctioning post."), nodes);
    }

    private PostMaster headOfficeSanctionPost(PostMaster applicantPost, PostMaster acceptingPost,
                                              Posting posting, LocalDate date) {
        PostAuthorityResolver.Resolution md = postAuthorityResolver.resolve(
                PostAuthorityType.HEAD_OF_ORGANISATION, PostAuthorityResolver.ScopeKey.NONE, date);
        if (md.post() != null && md.post().getId().equals(acceptingPost.getId())) {
            return acceptingPost;
        }

        String departmentName = applicantPost.getDepartment().getName().toUpperCase(Locale.ROOT);
        PostMaster requiredPost;
        if (departmentName.contains("OPERATION") || departmentName.contains("MARKETING")
                || departmentName.equals("O/M")) {
            FunctionalRoleMaster gmRole = functionalRoles.findByRoleCode("GM_OPERATIONS_MARKETING")
                    .orElseThrow(() -> new LeaveRouteConfigurationException("SANCTION_AUTHORITY_INCUMBENT_NOT_FOUND",
                            "GM (Operations/Marketing) is missing from the authority catalogue.", "AUTHORITY_POST"));
            requiredPost = resolveAuthority(gmRole, "GLOBAL", applicantPost, posting, date).post();
        } else {
            PostAuthorityResolver.ScopeKey scope = PostAuthorityResolver.ScopeKey.department(
                    applicantPost.getDepartment().getId());
            PostAuthorityResolver.Resolution director = postAuthorityResolver.resolve(PostAuthorityType.DIRECTOR, scope, date);
            PostAuthorityResolver.Resolution required = director.isNoConfiguration()
                    ? postAuthorityResolver.resolve(PostAuthorityType.HOD, scope, date) : director;
            if (required.status() != PostAuthorityResolver.ResolutionStatus.RESOLVED) {
                fail("HEAD_OFFICE_SANCTION_AUTHORITY_UNRESOLVED", required.message(), "AUTHORITY_POST");
            }
            requiredPost = required.post();
        }

        if (requiredPost.getId().equals(acceptingPost.getId())) {
            return acceptingPost;
        }
        return hierarchyLevel(acceptingPost) > hierarchyLevel(requiredPost) ? requiredPost : acceptingPost;
    }

    private int hierarchyLevel(PostMaster post) {
        GradeScaleMaster scale = post.getDesignation() == null ? null : post.getDesignation().getGradeScale();
        if (scale == null || !scale.isActive()) {
            fail("DESIGNATION_SCALE_NOT_CONFIGURED", "Authority post has no active grade/scale.", "DESIGNATION_SCALE");
        }
        return scale.getHierarchyLevel();
    }

    private Posting currentPosting(PostMaster post){
        boolean hasOffice=post.getRegionalOffice()!=null,hasDpc=post.getDepartmentalPurchaseCentre()!=null;
        if(hasOffice==hasDpc)fail("CURRENT_POSTING_NOT_RESOLVED","Sanctioned post must resolve to exactly one RO/HO or DPC posting.","POSTING");
        if(hasDpc){DepartmentalPurchaseCentre dpc=post.getDepartmentalPurchaseCentre();RegionalOffice office=dpc.getRegionalOffice();
            if(!dpc.isActive()||office==null||!office.isActive())fail("CURRENT_POSTING_NOT_RESOLVED","DPC posting or controlling office is inactive.","POSTING");
            return new Posting(office,dpc.getCode(),dpc.getName(),"FIELD",dpc.getId());}
        RegionalOffice office=post.getRegionalOffice();
        if(!office.isActive())fail("CURRENT_POSTING_NOT_RESOLVED","Posting office is inactive.","POSTING");
        return new Posting(office,office.getCode(),office.getName(),office.getOfficeType()==OfficeType.HEAD_OFFICE?"HEAD_OFFICE":"FIELD",null);
    }

    /**
     * POST-08 bridge: MANAGING_DIRECTOR/HOD/DIRECTOR/REGIONAL_MANAGER/DPC_MANAGER role codes are
     * resolved via PostAuthorityResolver (post-authority configuration + effective incumbency),
     * never via Functional Role or LeaveAuthorityPostAssignment - see PostAuthorityRoleCodes. Fail
     * codes are chosen per call site to preserve each pre-existing error contract; PostAuthorityResolver's
     * own message is reused directly since it is already a clear, actionable domain message.
     */
    private Authority resolveViaPostAuthority(PostAuthorityType type,PostAuthorityResolver.ScopeKey scope,FunctionalRoleMaster role,LocalDate date,
                                               String notFoundCode,String ambiguousCode,String area){
        PostAuthorityResolver.Resolution r=postAuthorityResolver.resolve(type,scope,date);
        if(r.status()==PostAuthorityResolver.ResolutionStatus.VACANT)fail(notFoundCode,r.message(),area);
        if(r.status()==PostAuthorityResolver.ResolutionStatus.AMBIGUOUS)fail(ambiguousCode,r.message(),area);
        return new Authority(r.holder(),r.post(),role,"SANCTIONED_POST");
    }

    /**
     * CVO/VO remain the one genuine Functional Role exception (JCI Vigilance governance is not a
     * POST-08 authority type - see class javadoc). Every role code that maps to one of the five
     * POST-08 types (see {@link PostAuthorityRoleCodes}, including DIRECTOR_FINANCE -&gt; DIRECTOR)
     * is resolved EXCLUSIVELY through {@link #postAuthorityResolver} - no Functional Role or
     * LeaveAuthorityPostAssignment lookup is ever consulted for those, regardless of which of
     * this resolver's two call sites (a rule's own sanctionFunctionalRole, or a leave-policy
     * override) reached this method. Any other role code (e.g. a bespoke charge with no POST-08
     * equivalent) keeps using the legacy LeaveAuthorityPostAssignment sanctioned-post mapping.
     */
    private Authority resolveAuthority(FunctionalRoleMaster role,String scope,PostMaster applicantPost,Posting posting,LocalDate date){
        if(CVO.equals(role.getRoleCode())){
            var effective=roles.findActiveByRoleCode(CVO,date);
            if(effective.isEmpty() && date.isBefore(ExternalOfficerService.today())) effective=roles.findEffectiveByRoleCode(CVO,date);
            List<EmployeeFunctionalRoleAssignment> holders=effective.stream()
                .filter(a->a.getRole().isActive()&&a.getEmployee().getStatus()==EmployeeStatus.ACTIVE)
                .filter(a->chargeEligibility!=null?chargeEligibility.eligible(a.getEmployee(),date):!a.getEmployee().isExternalOfficer()||a.getEmployee().hasActiveExternalCharge(date)).toList();
            if(holders.isEmpty())fail("FUNCTIONAL_CHARGE_NOT_ASSIGNED","No effective CVO functional-charge holder is assigned.","FUNCTIONAL_CHARGE");
            if(holders.size()!=1)fail("MULTIPLE_FUNCTIONAL_CHARGE_HOLDERS","Multiple effective CVO functional-charge holders are assigned.","FUNCTIONAL_CHARGE");
            Employee holder=holders.get(0).getEmployee();return new Authority(holder,null,role,"FUNCTIONAL_CHARGE");}

        Long officeId="APPLICANT_OFFICE".equals(scope)?posting.controllingOffice().getId():null;
        Optional<PostAuthorityType> postType=PostAuthorityRoleCodes.forRoleCode(role.getRoleCode());
        if(postType.isPresent()){
            PostAuthorityType type=postType.get();
            if(type==PostAuthorityType.HEAD_OF_ORGANISATION){
                return resolveViaPostAuthority(type,PostAuthorityResolver.ScopeKey.NONE,role,date,
                        "SANCTION_AUTHORITY_INCUMBENT_NOT_FOUND","SANCTION_AUTHORITY_INCUMBENT_AMBIGUOUS","AUTHORITY_POST");
            }
            if(type==PostAuthorityType.HOD||type==PostAuthorityType.DIRECTOR){
                // applicantPost.getDepartment() is guaranteed non-null here: resolve() already
                // fails DEPARTMENT_NOT_RESOLVED before any authority resolution is attempted.
                boolean isHod=type==PostAuthorityType.HOD;
                return resolveViaPostAuthority(type,PostAuthorityResolver.ScopeKey.department(applicantPost.getDepartment().getId()),role,date,
                        isHod?"FUNCTIONAL_CHARGE_NOT_ASSIGNED":"SANCTION_AUTHORITY_INCUMBENT_NOT_FOUND",
                        isHod?"MULTIPLE_FUNCTIONAL_CHARGE_HOLDERS":"SANCTION_AUTHORITY_INCUMBENT_AMBIGUOUS",
                        isHod?"FUNCTIONAL_CHARGE":"AUTHORITY_POST");
            }
            if(type==PostAuthorityType.REGIONAL_MANAGER){
                if(officeId==null)fail("SANCTION_AUTHORITY_INCUMBENT_NOT_FOUND","REGIONAL_MANAGER authority requires an office-scoped rule (APPLICANT_OFFICE); no controlling office is available for this resolution.","AUTHORITY_POST");
                return resolveViaPostAuthority(type,PostAuthorityResolver.ScopeKey.regionalOffice(officeId),role,date,
                        "SANCTION_AUTHORITY_INCUMBENT_NOT_FOUND","SANCTION_AUTHORITY_INCUMBENT_AMBIGUOUS","AUTHORITY_POST");
            }
            if(type==PostAuthorityType.DPC_MANAGER){
                if(posting.dpcId()==null)fail("SANCTION_AUTHORITY_INCUMBENT_NOT_FOUND","DPC_MANAGER authority requires the applicant's current posting to be a DPC; no DPC is available for this resolution.","AUTHORITY_POST");
                return resolveViaPostAuthority(type,PostAuthorityResolver.ScopeKey.dpc(posting.dpcId()),role,date,
                        "SANCTION_AUTHORITY_INCUMBENT_NOT_FOUND","SANCTION_AUTHORITY_INCUMBENT_AMBIGUOUS","AUTHORITY_POST");
            }
        }

        List<LeaveAuthorityPostAssignment> mappings=authorityPosts.findEffective(role.getRoleCode(),officeId,date).stream()
                .filter(a->a.getPost().isActive()).toList();
        if(mappings.isEmpty())fail("SANCTION_AUTHORITY_INCUMBENT_NOT_FOUND","No effective sanctioned-post mapping exists for authority "+role.getRoleCode()+".","AUTHORITY_POST");
        if(mappings.size()!=1)fail("SANCTION_AUTHORITY_INCUMBENT_AMBIGUOUS","Multiple effective sanctioned-post mappings exist for authority "+role.getRoleCode()+".","AUTHORITY_POST");
        PostMaster post=mappings.get(0).getPost();return new Authority(currentIncumbent(post,date),post,role,"SANCTIONED_POST");
    }

    private Employee firstReportingOfficer(PostMaster post,LocalDate date){
        if(post.getOperationalReportingPost()==null)fail("REPORTING_POST_NOT_RESOLVED","Applicant post has no operational reporting post.","REPORTING_HIERARCHY");
        return currentIncumbent(post.getOperationalReportingPost(),date);
    }

    private List<RouteNode> buildRoute(Employee applicant,PostMaster applicantPost,Employee authority,LocalDate date){
        List<RouteNode> result=new ArrayList<>(); Set<Long> visitedPosts=new HashSet<>(); Set<Long> visitedEmployees=new HashSet<>();
        PostMaster post=applicantPost; visitedPosts.add(post.getId()); Employee current=applicant; visitedEmployees.add(applicant.getId());
        for(int depth=0;depth<MAX_ROUTE_DEPTH;depth++){
            var configured=reporting(current.getId(),date); Employee officer;
            if(configured.isPresent()) { officer=configured.get().employee(); post=configured.get().post(); }
            else {
                post=post==null?null:post.getOperationalReportingPost();
                if(post==null)fail("REPORTING_CHAIN_BROKEN","Reporting chain ended before the policy's final authority. Configure the missing reporting mapping.","REPORTING_HIERARCHY");
                if(!post.isActive())fail("REPORTING_POST_NOT_RESOLVED","Operational reporting post is inactive.","REPORTING_HIERARCHY");
                if(!visitedPosts.add(post.getId()))fail("REPORTING_CHAIN_CYCLE","Operational reporting-post cycle detected.","REPORTING_HIERARCHY");
                officer=currentIncumbent(post,date);
            }
            if(!visitedEmployees.add(officer.getId()))fail("REPORTING_CHAIN_CYCLE","Duplicate/cyclic reporting officer detected.","REPORTING_HIERARCHY");
            boolean sanction=officer.getId().equals(authority.getId());
            result.add(new RouteNode(officer,post,sanction?"SANCTIONING_AUTHORITY":"REPORTING_AUTHORITY"));
            if(sanction)return List.copyOf(result);
            current=officer;
        }
        fail("REPORTING_CHAIN_CYCLE","Reporting hierarchy exceeds safe depth.","REPORTING_HIERARCHY");return List.of();
    }
    private PostMaster currentPost(Long employeeId,LocalDate date){
        List<PostIncumbency> active=incumbencies.findByEmployeeIdAndActiveTrue(employeeId).stream()
                .filter(i->!i.getStartDate().isAfter(date)&&(i.getEndDate()==null||!i.getEndDate().isBefore(date)))
                .filter(i->i.getAssignmentType()==AssignmentType.SUBSTANTIVE)
                .filter(i->i.getPost()!=null&&i.getPost().isActive()).toList();
        if(active.isEmpty())fail("NO_SANCTIONED_POST","Employee does not currently hold a sanctioned post.","SANCTIONED_POST");
        if(active.size()!=1)fail("MULTIPLE_ACTIVE_SANCTIONED_POSTS","Employee has multiple current substantive sanctioned-post incumbencies.","SANCTIONED_POST");
        return active.get(0).getPost();
    }
    private Employee currentIncumbent(PostMaster post,LocalDate date){
        List<PostIncumbency> active=incumbencies.findByPostIdAndActiveTrue(post.getId()).stream()
                .filter(i->!i.getStartDate().isAfter(date)&&(i.getEndDate()==null||!i.getEndDate().isBefore(date)))
                .filter(i->i.getEmployee().getStatus()==EmployeeStatus.ACTIVE).toList();
        List<PostIncumbency> substantive=active.stream().filter(i->i.getAssignmentType()==AssignmentType.SUBSTANTIVE).toList();
        List<PostIncumbency> chosen=!substantive.isEmpty()?substantive:active.stream().filter(i->i.getAssignmentType()==AssignmentType.ADDITIONAL_CHARGE).toList();
        if(chosen.isEmpty())fail("REPORTING_POST_HAS_NO_INCUMBENT","Reporting post has no current active incumbent.","REPORTING_HIERARCHY");
        if(chosen.size()!=1)fail("REPORTING_POST_HAS_MULTIPLE_INCUMBENTS","Reporting post has multiple current incumbents.","REPORTING_HIERARCHY");
        return chosen.get(0).getEmployee();
    }
    private static void fail(String code, String message, String area){throw new LeaveRouteConfigurationException(code, message, area);}

    @Transactional public Resolution snapshot(LeaveApplication leave){
        if(steps.existsByLeaveApplicationId(leave.getId()))return resolutionFromSnapshotNotSupported();
        String override=leave.getPolicySnapshot()==null||leave.getPolicySnapshot().get("authorityRoleCode")==null?null:String.valueOf(leave.getPolicySnapshot().get("authorityRoleCode"));
        LocalDate routingDate = LocalDate.now(routingClock);
        Resolution resolution=resolve(leave.getEmployee().getId(),routingDate,override); int sequence=1;
        for(RouteNode n:resolution.route())steps.save(new LeaveApplicationRouteStep(leave,null,sequence++,n.employee(),n.post(),
                "SANCTIONING_AUTHORITY".equals(n.type())?resolution.authorityRole():null,n.type(),resolution.rule(),resolution,routingDate));
        return resolution;
    }
    @Transactional public Resolution snapshot(StationLeaveRequest station,LocalDate date){
        if(steps.existsByStationLeaveRequestId(station.getId()))return resolutionFromSnapshotNotSupported();
        Resolution resolution=resolve(station.getEmployee().getId(),date); int sequence=1;
        for(RouteNode n:resolution.route())steps.save(new LeaveApplicationRouteStep(null,station,sequence++,n.employee(),n.post(),
                "SANCTIONING_AUTHORITY".equals(n.type())?resolution.authorityRole():null,n.type(),resolution.rule(),resolution,date));
        return resolution;
    }
    public void assertCommonRoute(List<LeaveApplication> group) {
        List<String> expected=null;
        for(var app:group){
            var route=steps.findByLeaveApplicationIdOrderBySequenceNo(app.getId()).stream()
                    .map(s->s.getSequenceNo()+":"+s.getAuthorityEmployee().getId()+":"+s.getStepType()).toList();
            if(route.isEmpty() || (expected!=null&&!expected.equals(route)))throw new BusinessRuleViolationException("Combined CL/RH segments require one common authority route; no partial submission was made");
            expected=route;
        }
    }
    private Resolution resolutionFromSnapshotNotSupported(){throw new BusinessRuleViolationException("Route snapshot already exists and cannot be silently recalculated");}
    // Bulk diagnostics catches expected configuration gaps and returns them as unresolved rows.
    // Do not poison its shared read transaction when a preview finds such a gap.
    @Transactional(readOnly = true, noRollbackFor = LeaveRouteConfigurationException.class)
    public LeaveSanctionRoutePreview preview(Long employeeId,LocalDate date){Resolution r=resolve(employeeId,date);
        GradeScaleMaster scale=r.applicantPost().getDesignation().getGradeScale();
        return new LeaveSanctionRoutePreview(r.applicant().getId(),r.applicant().getEmployeeCode(),r.applicant().getFullName(),
                r.posting().name(),r.posting().code(),r.applicantPost().getPostCode(),
                r.applicantPost().getDesignation().getTitle(),scale.getScaleCode(),scale.getHierarchyLevel(),r.applicantPost().getDepartment().getName(),
                roles.findActiveByEmployeeId(employeeId,date).stream().map(a->a.getRole().getRoleName()).toList(),r.rule().getId(),
                r.rule().getRuleCode(),r.rule().getVersion(),r.rule().getEffectiveFrom(),r.rule().getEffectiveTo(),r.rule().getSourceReference(),
                r.authorityRole().getRoleName(),r.sanctionAuthority().getEmployeeCode(),r.sanctionAuthority().getFullName(),
                r.sanctionAuthority().getDesignation().getTitle(),r.authority().post()==null?null:r.authority().post().getPostCode(),r.functionalRouting(),
                r.route().stream().map(n->new LeaveSanctionRoutePreview.RouteStep(r.route().indexOf(n)+1,n.employee().getEmployeeCode(),
                    n.employee().getFullName(),n.post()==null?null:n.post().getPostCode(),n.post()==null?n.employee().getDesignation().getTitle():n.post().getDesignation().getTitle(),n.type())).toList());}
    public LeaveSanctionRoutePreview previewByEmployeeCode(String employeeCode, LocalDate date) {
        Employee employee = employees.findByEmployeeCode(employeeCode.trim())
                .orElseThrow(() -> new BusinessRuleViolationException("No employee found with code " + employeeCode));
        return preview(employee.getId(), date);
    }
    public List<LeaveSanctionRuleResponse> listRules(){return rules.findAllByOrderByRuleCodeAscVersionDesc().stream().map(LeaveSanctionRuleResponse::from).toList();}
    public LeaveSanctionRuleResponse rule(Long id){return LeaveSanctionRuleResponse.from(rules.findById(id).orElseThrow(()->new BusinessRuleViolationException("Leave sanction rule not found")));}
    public Employee nextLeaveAssignee(Long applicationId,Long currentEmployeeId){
        List<LeaveApplicationRouteStep> route=steps.findByLeaveApplicationIdOrderBySequenceNo(applicationId);
        for(int i=0;i<route.size();i++)if(route.get(i).getAuthorityEmployee().getId().equals(currentEmployeeId)){
            if(i+1>=route.size())throw new BusinessRuleViolationException("Application is already with the final sanctioning authority");
            return route.get(i+1).getAuthorityEmployee();
        }
        throw new org.springframework.security.access.AccessDeniedException("Actor is not a snapshotted authority in this route");
    }
    public boolean isFinalLeaveAuthority(Long applicationId,Long employeeId){
        List<LeaveApplicationRouteStep> route=steps.findByLeaveApplicationIdOrderBySequenceNo(applicationId);
        return !route.isEmpty()&&"SANCTIONING_AUTHORITY".equals(route.get(route.size()-1).getStepType())
                &&route.get(route.size()-1).getAuthorityEmployee().getId().equals(employeeId);
    }
    public Employee nextStationAssignee(Long requestId,Long currentEmployeeId){
        List<LeaveApplicationRouteStep> route=steps.findByStationLeaveRequestIdOrderBySequenceNo(requestId);
        for(int i=0;i<route.size();i++)if(route.get(i).getAuthorityEmployee().getId().equals(currentEmployeeId)){
            if(i+1>=route.size())throw new BusinessRuleViolationException("Station Leave is already with the final sanctioning authority");
            return route.get(i+1).getAuthorityEmployee();
        }
        throw new org.springframework.security.access.AccessDeniedException("Actor is not a snapshotted authority in this route");
    }
    public boolean isFinalStationAuthority(Long requestId,Long employeeId){
        List<LeaveApplicationRouteStep> route=steps.findByStationLeaveRequestIdOrderBySequenceNo(requestId);
        return !route.isEmpty()&&"SANCTIONING_AUTHORITY".equals(route.get(route.size()-1).getStepType())
                &&route.get(route.size()-1).getAuthorityEmployee().getId().equals(employeeId);
    }
}
