package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LeaveSanctionAuthorityResolverTest {
 @Mock EmployeeRepository employees; @Mock PostIncumbencyRepository incumbencies;
 @Mock EmployeeFunctionalRoleAssignmentRepository roleAssignments; @Mock LeaveSanctionRuleRepository rules;
 @Mock FunctionalRoleMasterRepository functionalRoles; @Mock LeaveAuthorityPostAssignmentRepository authorityPosts;
 @Mock LeaveApplicationRouteStepRepository steps; @Mock PostAuthorityResolver postAuthorityResolver;
 LeaveSanctionAuthorityResolver resolver; LocalDate date=LocalDate.of(2026,9,18);
 Employee applicant,ro,md; RegionalOffice headOffice; Department department; PostMaster applicantPost,roPost,mdPost;
 FunctionalRoleMaster mdRole;

 @BeforeEach void setup(){resolver=new LeaveSanctionAuthorityResolver(employees,incumbencies,roleAssignments,functionalRoles,authorityPosts,rules,steps,postAuthorityResolver);
  department=department(1,"HR","Human Resources"); headOffice=office(1,OfficeType.HEAD_OFFICE);
  applicant=employee(1,"E1",department,designation(1,7)); ro=employee(2,"E2",department,designation(2,5)); md=employee(3,"E3",department,designation(3,1));
  applicantPost=post(1,"P1",applicant.getDesignation()); roPost=post(2,"P2",ro.getDesignation()); mdPost=post(3,"P3",md.getDesignation());
  applicantPost.setOperationalReportingPost(roPost); roPost.setOperationalReportingPost(mdPost);
  lenient().when(employees.findById(1L)).thenReturn(Optional.of(applicant)); lenient().when(incumbencies.findByEmployeeIdAndActiveTrue(1L)).thenReturn(List.of(inc(applicantPost,applicant)));
  lenient().when(incumbencies.findByPostIdAndActiveTrue(2L)).thenReturn(List.of(inc(roPost,ro)));
  lenient().when(roleAssignments.findActiveByEmployeeId(1L,date)).thenReturn(List.of()); mdRole=role("MANAGING_DIRECTOR");
 }

 /** DIRECTOR_FINANCE is bridged to POST-08 DIRECTOR (PostAuthorityRoleCodes) - resolved exclusively via
  * approved Director configuration + effective post incumbency, never a DIRECTOR_FINANCE Functional Role assignment. */
 @Test void hoBelowManagerHr_resolvesDirectorFinanceViaPostAuthority_neverViaFunctionalRole(){
  FunctionalRoleMaster df=role("DIRECTOR_FINANCE"); LeaveSanctionRule rule=rule("HO_HR",90,df,department,7,15,"GLOBAL");
  when(rules.findEffective(date)).thenReturn(List.of(rule));
  postAuthority(PostAuthorityType.DIRECTOR,PostAuthorityResolver.ScopeKey.department(1L),md,mdPost);
  routeToMd(); var result=resolver.resolve(1L,date);
  assertThat(result.rule().getRuleCode()).isEqualTo("HO_HR"); assertThat(result.sanctionAuthority()).isSameAs(md);
  assertThat(result.route()).extracting(LeaveSanctionAuthorityResolver.RouteNode::type).containsExactly("REPORTING_AUTHORITY","SANCTIONING_AUTHORITY");
  verify(authorityPosts,never()).findEffective(eq("DIRECTOR_FINANCE"),any(),any());
  verify(roleAssignments,never()).findActiveByRoleCodeAndDepartment(eq("DIRECTOR_FINANCE"),any(),any());
 }

 @Test void hoManagerAndAbove_resolvesMd(){
  Designation manager=designation(9,6); ReflectionTestUtils.setField(applicantPost,"designation",manager);
  LeaveSanctionRule rule=rule("HO_MANAGER_AND_ABOVE",100,mdRole,null,1,6,"GLOBAL");
  when(rules.findEffective(date)).thenReturn(List.of(rule));
  postAuthority(PostAuthorityType.HEAD_OF_ORGANISATION,PostAuthorityResolver.ScopeKey.NONE,md,mdPost); routeToMd();
  assertThat(resolver.resolve(1L,date).sanctionAuthority()).isSameAs(md);
 }

 @Test void fieldEmployee_resolvesRespectiveRegionalManager(){
  RegionalOffice region=office(8,OfficeType.REGIONAL_OFFICE); applicantPost.setRegionalOffice(region);
  FunctionalRoleMaster rm=role("REGIONAL_MANAGER"); LeaveSanctionRule rule=rule("FIELD_OTHER",10,rm,null,null,null,"APPLICANT_OFFICE"); ReflectionTestUtils.setField(rule,"officeCategory","FIELD");
  when(rules.findEffective(date)).thenReturn(List.of(rule));
  postAuthority(PostAuthorityType.REGIONAL_MANAGER,PostAuthorityResolver.ScopeKey.regionalOffice(8L),md,mdPost); routeToMd();
  assertThat(resolver.resolve(1L,date).sanctionAuthority()).isSameAs(md);
 }

 @Test void policyOverride_director_resolvesViaPostAuthority_departmentScoped(){
  FunctionalRoleMaster directorRole=role("DIRECTOR");
  LeaveSanctionRule rule=rule("A",90,mdRole,department,7,15,"GLOBAL"); when(rules.findEffective(date)).thenReturn(List.of(rule));
  when(functionalRoles.findByRoleCode("DIRECTOR")).thenReturn(Optional.of(directorRole));
  postAuthority(PostAuthorityType.DIRECTOR,PostAuthorityResolver.ScopeKey.department(1L),md,mdPost);
  routeToMd();
  assertThat(resolver.resolve(1L,date,"DIRECTOR").sanctionAuthority()).isSameAs(md);
  assertThat(resolver.resolve(1L,date,"DIRECTOR").authorityRole()).isSameAs(directorRole);
 }

 @Test void policyOverride_director_vacant_failsClosed(){
  FunctionalRoleMaster directorRole=role("DIRECTOR");
  LeaveSanctionRule rule=rule("A",90,mdRole,department,7,15,"GLOBAL"); when(rules.findEffective(date)).thenReturn(List.of(rule));
  when(functionalRoles.findByRoleCode("DIRECTOR")).thenReturn(Optional.of(directorRole));
  postAuthorityVacant(PostAuthorityType.DIRECTOR,PostAuthorityResolver.ScopeKey.department(1L),"No effective DIRECTOR configuration exists for department HR.");
  assertThatThrownBy(()->resolver.resolve(1L,date,"DIRECTOR")).hasMessage("SANCTION_AUTHORITY_INCUMBENT_NOT_FOUND");
 }

 @Test void policyOverride_director_ambiguous_failsClosed(){
  FunctionalRoleMaster directorRole=role("DIRECTOR");
  LeaveSanctionRule rule=rule("A",90,mdRole,department,7,15,"GLOBAL"); when(rules.findEffective(date)).thenReturn(List.of(rule));
  when(functionalRoles.findByRoleCode("DIRECTOR")).thenReturn(Optional.of(directorRole));
  postAuthorityAmbiguous(PostAuthorityType.DIRECTOR,PostAuthorityResolver.ScopeKey.department(1L),"Multiple effective DIRECTOR configurations exist for department HR.");
  assertThatThrownBy(()->resolver.resolve(1L,date,"DIRECTOR")).hasMessage("SANCTION_AUTHORITY_INCUMBENT_AMBIGUOUS");
 }

 @Test void unlistedDepartment_returnsRuleNotFound(){when(rules.findEffective(date)).thenReturn(List.of());
  assertThatThrownBy(()->resolver.resolve(1L,date)).isInstanceOf(BusinessRuleViolationException.class).hasMessage("SANCTION_POLICY_NOT_CONFIGURED");}

 @Test void equallyPrioritizedRules_areAmbiguous(){LeaveSanctionRule a=rule("A",90,mdRole,department,7,15,"GLOBAL"),b=rule("B",90,mdRole,department,7,15,"GLOBAL"); when(rules.findEffective(date)).thenReturn(List.of(a,b));
  assertThatThrownBy(()->resolver.resolve(1L,date)).hasMessage("LEAVE_SANCTION_RULE_AMBIGUOUS");}

 @Test void missingAndMultipleIncumbents_failSafely(){LeaveSanctionRule rule=rule("A",90,mdRole,department,7,15,"GLOBAL"); when(rules.findEffective(date)).thenReturn(List.of(rule));
  postAuthorityVacant(PostAuthorityType.HEAD_OF_ORGANISATION,PostAuthorityResolver.ScopeKey.NONE,"No effective HEAD_OF_ORGANISATION configuration exists.");
  assertThatThrownBy(()->resolver.resolve(1L,date)).hasMessage("SANCTION_AUTHORITY_INCUMBENT_NOT_FOUND");
  postAuthorityAmbiguous(PostAuthorityType.HEAD_OF_ORGANISATION,PostAuthorityResolver.ScopeKey.NONE,"Multiple effective HEAD_OF_ORGANISATION configurations exist.");
  assertThatThrownBy(()->resolver.resolve(1L,date)).hasMessage("SANCTION_AUTHORITY_INCUMBENT_AMBIGUOUS");}

 @Test void reportingCycle_failsSafely(){LeaveSanctionRule rule=rule("A",90,mdRole,department,7,15,"GLOBAL"); when(rules.findEffective(date)).thenReturn(List.of(rule));
  postAuthority(PostAuthorityType.HEAD_OF_ORGANISATION,PostAuthorityResolver.ScopeKey.NONE,md,mdPost);
  roPost.setOperationalReportingPost(applicantPost); when(incumbencies.findByPostIdAndActiveTrue(2L)).thenReturn(List.of(inc(roPost,ro)));
  assertThatThrownBy(()->resolver.resolve(1L,date)).hasMessage("REPORTING_CHAIN_CYCLE");}

 @Test void brokenChainOrUnreachableAuthority_returnsRouteMismatch(){LeaveSanctionRule rule=rule("A",90,mdRole,department,7,15,"GLOBAL"); when(rules.findEffective(date)).thenReturn(List.of(rule));
  postAuthority(PostAuthorityType.HEAD_OF_ORGANISATION,PostAuthorityResolver.ScopeKey.NONE,md,mdPost);
  roPost.setOperationalReportingPost(null); when(incumbencies.findByPostIdAndActiveTrue(2L)).thenReturn(List.of(inc(roPost,ro)));
  assertThatThrownBy(()->resolver.resolve(1L,date)).hasMessage("REPORTING_CHAIN_BROKEN");}

 @Test void noSanctionedPost_isControlled(){when(incumbencies.findByEmployeeIdAndActiveTrue(1L)).thenReturn(List.of());
  assertThatThrownBy(()->resolver.resolve(1L,date)).hasMessage("NO_SANCTIONED_POST");}

 @Test void multipleSubstantivePosts_areControlled(){when(incumbencies.findByEmployeeIdAndActiveTrue(1L))
   .thenReturn(List.of(inc(applicantPost,applicant),inc(roPost,applicant)));
  assertThatThrownBy(()->resolver.resolve(1L,date)).hasMessage("MULTIPLE_ACTIVE_SANCTIONED_POSTS");}

 @Test void missingScale_isControlled(){ReflectionTestUtils.setField(applicantPost,"designation",new Designation("Unscaled"));
  assertThatThrownBy(()->resolver.resolve(1L,date)).hasMessage("DESIGNATION_SCALE_NOT_CONFIGURED");}

 @Test void reportingPostWithoutIncumbent_isControlled(){when(incumbencies.findByPostIdAndActiveTrue(2L)).thenReturn(List.of());
  LeaveSanctionRule rule=rule("A",90,mdRole,department,7,15,"GLOBAL");when(rules.findEffective(date)).thenReturn(List.of(rule));
  assertThatThrownBy(()->resolver.resolve(1L,date)).hasMessage("REPORTING_POST_HAS_NO_INCUMBENT");}

 @Test void voReporterWithoutCvoCharge_isControlled(){FunctionalRoleMaster vo=role("VIGILANCE_OFFICER"),cvo=role("CHIEF_VIGILANCE_OFFICER");
  when(roleAssignments.findActiveByEmployeeId(2L,date)).thenReturn(List.of(assignment(vo,ro,null)));
  when(functionalRoles.findByRoleCode("CHIEF_VIGILANCE_OFFICER")).thenReturn(Optional.of(cvo));
  when(roleAssignments.findActiveByRoleCode("CHIEF_VIGILANCE_OFFICER",date)).thenReturn(List.of());
  LeaveSanctionRule rule=rule("A",90,mdRole,department,7,15,"GLOBAL");when(rules.findEffective(date)).thenReturn(List.of(rule));
  assertThatThrownBy(()->resolver.resolve(1L,date)).hasMessage("FUNCTIONAL_CHARGE_NOT_ASSIGNED");}

 @Test void multipleCvoHolders_areControlled(){FunctionalRoleMaster vo=role("VIGILANCE_OFFICER"),cvo=role("CHIEF_VIGILANCE_OFFICER");
  when(roleAssignments.findActiveByEmployeeId(2L,date)).thenReturn(List.of(assignment(vo,ro,null)));
  when(functionalRoles.findByRoleCode("CHIEF_VIGILANCE_OFFICER")).thenReturn(Optional.of(cvo));
  when(roleAssignments.findActiveByRoleCode("CHIEF_VIGILANCE_OFFICER",date))
    .thenReturn(List.of(assignment(cvo,md,null),assignment(cvo,ro,null)));
  LeaveSanctionRule rule=rule("A",90,mdRole,department,7,15,"GLOBAL");when(rules.findEffective(date)).thenReturn(List.of(rule));
  assertThatThrownBy(()->resolver.resolve(1L,date)).hasMessage("MULTIPLE_FUNCTIONAL_CHARGE_HOLDERS");}

 @Test void voCanReportToFunctionalCvoWithoutASanctionedCvoPost(){
  FunctionalRoleMaster cvo=role("CHIEF_VIGILANCE_OFFICER");
  when(rules.findEffective(date)).thenReturn(List.of(rule("VIG",90,cvo,department,7,15,"GLOBAL")));
  when(roleAssignments.findActiveByRoleCode("CHIEF_VIGILANCE_OFFICER",date)).thenReturn(List.of(assignment(cvo,md,null)));
  ReportingAuthorityService reporting=mock(ReportingAuthorityService.class);
  when(reporting.resolve(1L,date)).thenReturn(Optional.of(new SupervisorResolutionService.SupervisorResolution(md,null)));
  resolver.setReportingAuthorities(reporting);
  var resolution=resolver.resolve(1L,date);
  assertThat(resolution.sanctionAuthority()).isSameAs(md);
  assertThat(resolution.authority().post()).isNull();
  assertThat(resolution.route()).hasSize(1);
  assertThat(resolution.route().getFirst().post()).isNull();
  assertThat(resolver.preview(1L,date).route()).hasSize(1);
 }

 // ---------------------------------------------------------------- POST-08: MD/HOD/DIRECTOR/RM/DPC_MANAGER never consult Functional Role

 @Test void md_resolvesViaPostAuthority_neverFunctionalRoleOrLeaveAuthorityPostAssignment(){
  Designation manager=designation(9,6); ReflectionTestUtils.setField(applicantPost,"designation",manager);
  LeaveSanctionRule rule=rule("HO_MANAGER_AND_ABOVE",100,mdRole,null,1,6,"GLOBAL");
  when(rules.findEffective(date)).thenReturn(List.of(rule));
  postAuthority(PostAuthorityType.HEAD_OF_ORGANISATION,PostAuthorityResolver.ScopeKey.NONE,md,mdPost);
  routeToMd();
  resolver.resolve(1L,date);
  verify(authorityPosts,never()).findEffective(eq("MANAGING_DIRECTOR"),any(),any());
 }

 @Test void hod_viaPolicyOverride_neverConsultsFunctionalRole(){
  FunctionalRoleMaster hodRole=role("HOD");
  LeaveSanctionRule rule=rule("A",90,mdRole,department,7,15,"GLOBAL"); when(rules.findEffective(date)).thenReturn(List.of(rule));
  when(functionalRoles.findByRoleCode("HOD")).thenReturn(Optional.of(hodRole));
  postAuthority(PostAuthorityType.HOD,PostAuthorityResolver.ScopeKey.department(1L),md,mdPost);
  routeToMd();
  resolver.resolve(1L,date,"HOD");
  verify(roleAssignments,never()).findActiveByRoleCodeAndDepartment(eq("HOD"),any(),any());
 }

 @Test void regionalManager_neverConsultsFunctionalRoleOrLeaveAuthorityPostAssignment(){
  RegionalOffice region=office(8,OfficeType.REGIONAL_OFFICE); applicantPost.setRegionalOffice(region);
  FunctionalRoleMaster rm=role("REGIONAL_MANAGER"); LeaveSanctionRule rule=rule("FIELD_OTHER",10,rm,null,null,null,"APPLICANT_OFFICE"); ReflectionTestUtils.setField(rule,"officeCategory","FIELD");
  when(rules.findEffective(date)).thenReturn(List.of(rule));
  postAuthority(PostAuthorityType.REGIONAL_MANAGER,PostAuthorityResolver.ScopeKey.regionalOffice(8L),md,mdPost);
  routeToMd();
  resolver.resolve(1L,date);
  verify(authorityPosts,never()).findEffective(eq("REGIONAL_MANAGER"),any(),any());
 }

 @Test void dpcManager_resolvesViaPostAuthority_scopedToApplicantsDpc_neverFunctionalRole(){
  RegionalOffice region=office(8,OfficeType.REGIONAL_OFFICE);
  in.gov.jci.hrms.entity.DepartmentalPurchaseCentre dpc=new in.gov.jci.hrms.entity.DepartmentalPurchaseCentre(region,"D1","DPC One","Nadia","West Bengal",true);
  ReflectionTestUtils.setField(dpc,"id",77L);
  applicantPost.setRegionalOffice(null); applicantPost.setDepartmentalPurchaseCentre(dpc);
  FunctionalRoleMaster dpcMgr=role("DPC_MANAGER"); LeaveSanctionRule rule=rule("FIELD_DPC",10,dpcMgr,null,null,null,"APPLICANT_OFFICE"); ReflectionTestUtils.setField(rule,"officeCategory","FIELD");
  when(rules.findEffective(date)).thenReturn(List.of(rule));
  postAuthority(PostAuthorityType.DPC_MANAGER,PostAuthorityResolver.ScopeKey.dpc(77L),md,mdPost);
  routeToMd();
  assertThat(resolver.resolve(1L,date).sanctionAuthority()).isSameAs(md);
  verify(authorityPosts,never()).findEffective(eq("DPC_MANAGER"),any(),any());
 }

 @Test void dpcManager_withoutDpcPosting_failsClosed_neverConsultsFunctionalRole(){
  // applicant is posted at a plain Regional Office (headOffice), not a DPC.
  FunctionalRoleMaster dpcMgr=role("DPC_MANAGER"); LeaveSanctionRule rule=rule("FIELD_DPC",10,dpcMgr,null,null,null,"APPLICANT_OFFICE"); ReflectionTestUtils.setField(rule,"officeCategory","HEAD_OFFICE");
  when(rules.findEffective(date)).thenReturn(List.of(rule));
  assertThatThrownBy(()->resolver.resolve(1L,date)).hasMessage("SANCTION_AUTHORITY_INCUMBENT_NOT_FOUND");
  verify(authorityPosts,never()).findEffective(eq("DPC_MANAGER"),any(),any());
 }

 @Test void belowE1_usesApplicantsThreePostStages_andAcceptingAuthorityAsFinal(){
  acceptingRule(10);
  Employee admin=employee(4,"ADMIN",department,designation(4,4));
  PostMaster adminPost=post(4,"ADMIN-POST",admin.getDesignation());
  applicantPost.setAdministrativeReportingPost(adminPost);
  when(incumbencies.findByPostIdAndActiveTrue(4L)).thenReturn(List.of(inc(adminPost,admin)));
  // Deliberately different from the officers' own reporting chain.
  roPost.setOperationalReportingPost(null);
  routeToMd();
  var result=resolver.resolve(1L,date);
  assertThat(result.route()).extracting(n->n.employee().getId()).containsExactly(2L,4L,3L);
  assertThat(result.route()).extracting(LeaveSanctionAuthorityResolver.RouteNode::type)
      .containsExactly("REPORTING_AUTHORITY","REPORTING_AUTHORITY","SANCTIONING_AUTHORITY");
  assertThat(result.sanctionAuthority()).isSameAs(md);
  assertThat(result.authority().post()).isSameAs(mdPost);
  verifyNoInteractions(authorityPosts,postAuthorityResolver);
 }

 @Test void belowE1_sharedReportingAndAcceptingOfficer_appearsOnceAtEnd(){
  acceptingRule(15); applicantPost.setAdministrativeReportingPost(roPost);
  applicantPost.setAcceptingAuthorityPost(roPost);
  var result=resolver.resolve(1L,date);
  assertThat(result.route()).hasSize(1);
  assertThat(result.route().get(0).type()).isEqualTo("SANCTIONING_AUTHORITY");
  assertThat(result.sanctionAuthority()).isSameAs(ro);
 }

 @Test void belowE1_missingAcceptingAuthority_isUnresolvedWithoutFallback(){
  acceptingRule(11); applicantPost.setAcceptingAuthorityPost(null);
  assertThatThrownBy(()->resolver.resolve(1L,date)).hasMessage("ACCEPTING_AUTHORITY_POST_NOT_CONFIGURED");
  verifyNoInteractions(authorityPosts,postAuthorityResolver);
 }

 @Test void belowE1_vacantAcceptingPost_isUnresolved(){
  acceptingRule(12);
  when(incumbencies.findByPostIdAndActiveTrue(3L)).thenReturn(List.of());
  assertThatThrownBy(()->resolver.resolve(1L,date)).hasMessage("REPORTING_POST_HAS_NO_INCUMBENT");
 }

 @Test void belowE1_selfAcceptingPost_isRejected(){
  acceptingRule(13); applicantPost.setAcceptingAuthorityPost(applicantPost);
  assertThatThrownBy(()->resolver.resolve(1L,date)).hasMessage("SELF_SANCTION_NOT_ALLOWED");
 }

 @Test void e1_keepsExistingDepartmentRule(){
  LeaveSanctionRule accepting=acceptingRule(9);
  LeaveSanctionRule existing=rule("EXISTING",90,mdRole,department,8,15,"GLOBAL");
  when(rules.findEffective(date)).thenReturn(List.of(accepting,existing));
  postAuthority(PostAuthorityType.HEAD_OF_ORGANISATION,PostAuthorityResolver.ScopeKey.NONE,md,mdPost);
  routeToMd();
  assertThat(resolver.resolve(1L,date).rule().getRuleCode()).isEqualTo("EXISTING");
 }

 @Test void belowE1_leaveCategoryOverrideStillTakesPrecedence(){
  acceptingRule(10);
  when(functionalRoles.findByRoleCode("MANAGING_DIRECTOR")).thenReturn(Optional.of(mdRole));
  postAuthority(PostAuthorityType.HEAD_OF_ORGANISATION,PostAuthorityResolver.ScopeKey.NONE,md,mdPost);
  applicantPost.setAcceptingAuthorityPost(roPost); routeToMd();
  assertThat(resolver.resolve(1L,date,"MANAGING_DIRECTOR").sanctionAuthority()).isSameAs(md);
 }

 private LeaveSanctionRule acceptingRule(int level){
  applicantPost.setDesignation(designation(10,level));
  applicantPost.setAcceptingAuthorityPost(mdPost);
  LeaveSanctionRule rule=rule("HO_BELOW_E1_POST_ACCEPTING_AUTHORITY",110,
      role("POST_ACCEPTING_AUTHORITY"),null,10,15,"GLOBAL");
  ReflectionTestUtils.setField(rule,"routingMode","POST_STRUCTURE");
  when(rules.findEffective(date)).thenReturn(List.of(rule)); return rule;
 }

 @Test void backdatedLeaveSnapshot_usesCurrentIndianDateForRuleAndRoute(){
  acceptingRule(15); routeToMd();
  // UTC is still the previous day: routing must use the Indian submission date.
  ReflectionTestUtils.setField(resolver,"routingClock",java.time.Clock.fixed(
      date.minusDays(1).atTime(20,0).toInstant(java.time.ZoneOffset.UTC),java.time.ZoneId.of("Asia/Kolkata")));
  LeaveApplication leave=mock(LeaveApplication.class);
  when(leave.getId()).thenReturn(216L); when(leave.getEmployee()).thenReturn(applicant);
  lenient().when(leave.getStartDate()).thenReturn(date.minusDays(2));
  var result=resolver.snapshot(leave);
  assertThat(result.rule().getRuleCode()).isEqualTo("HO_BELOW_E1_POST_ACCEPTING_AUTHORITY");
  verify(rules).findEffective(date);
  verify(leave,never()).getStartDate();
  var saved=org.mockito.ArgumentCaptor.forClass(LeaveApplicationRouteStep.class);
  verify(steps,times(2)).save(saved.capture());
  assertThat(saved.getAllValues()).allSatisfy(step ->
      assertThat(ReflectionTestUtils.getField(step,"businessDate")).isEqualTo(date));
 }

 // ---------------------------------------------------------------- route snapshot is never recalculated

 @Test void leaveSnapshot_whenAlreadyExists_isNeverRecalculated(){
  LeaveApplication leave=mock(LeaveApplication.class);
  when(leave.getId()).thenReturn(555L);
  when(steps.existsByLeaveApplicationId(555L)).thenReturn(true);

  assertThatThrownBy(()->resolver.snapshot(leave))
    .isInstanceOf(BusinessRuleViolationException.class)
    .hasMessageContaining("already exists");
  verify(rules,never()).findEffective(any());
 }

 private void routeToMd(){when(incumbencies.findByPostIdAndActiveTrue(3L)).thenReturn(List.of(inc(mdPost,md)));}
 private void authority(String code,FunctionalRoleMaster role,PostMaster post){LeaveAuthorityPostAssignment mapping=authorityMapping(role,post,null);when(authorityPosts.findEffective(code,null,date)).thenReturn(List.of(mapping));}
 private void postAuthority(PostAuthorityType type,PostAuthorityResolver.ScopeKey scope,Employee holder,PostMaster post){
  PostAuthorityResolver.Resolution r=new PostAuthorityResolver.Resolution(type,scope,date,PostAuthorityResolver.ResolutionStatus.RESOLVED,null,post,holder,AssignmentType.SUBSTANTIVE,null,null);
  lenient().when(postAuthorityResolver.resolve(eq(type),eq(scope),eq(date))).thenReturn(r);}
 private void postAuthorityVacant(PostAuthorityType type,PostAuthorityResolver.ScopeKey scope,String message){
  PostAuthorityResolver.Resolution r=new PostAuthorityResolver.Resolution(type,scope,date,PostAuthorityResolver.ResolutionStatus.VACANT,null,null,null,null,"NO_AUTHORITY_CONFIGURED",message);
  when(postAuthorityResolver.resolve(eq(type),eq(scope),eq(date))).thenReturn(r);}
 private void postAuthorityAmbiguous(PostAuthorityType type,PostAuthorityResolver.ScopeKey scope,String message){
  PostAuthorityResolver.Resolution r=new PostAuthorityResolver.Resolution(type,scope,date,PostAuthorityResolver.ResolutionStatus.AMBIGUOUS,null,null,null,null,"DUPLICATE_CONFIGURATION",message);
  when(postAuthorityResolver.resolve(eq(type),eq(scope),eq(date))).thenReturn(r);}
 private LeaveAuthorityPostAssignment authorityMapping(FunctionalRoleMaster role,PostMaster post,RegionalOffice office){LeaveAuthorityPostAssignment a=mock(LeaveAuthorityPostAssignment.class);lenient().when(a.getAuthorityRole()).thenReturn(role);lenient().when(a.getPost()).thenReturn(post);lenient().when(a.getOffice()).thenReturn(office);return a;}
 private Department department(long id,String code,String name){Department d=new Department(code,name);ReflectionTestUtils.setField(d,"id",id);return d;}
 private RegionalOffice office(long id,OfficeType type){RegionalOffice o=new RegionalOffice("O"+id,"Office","WB",CityClass.X,true);ReflectionTestUtils.setField(o,"id",id);o.setOfficeType(type);return o;}
 private Designation designation(long id,int level){Designation d=new Designation("D"+id);ReflectionTestUtils.setField(d,"id",id);GradeScaleMaster g=new GradeScaleMaster("G"+id,Cadre.EXECUTIVE,level,false,BigDecimal.ONE,BigDecimal.TEN);d.setGradeScale(g);return d;}
 private Employee employee(long id,String code,Department dep,Designation des){Employee e=new Employee(code,"A","B",code+"@x.test",LocalDate.of(2020,1,1),dep,des);ReflectionTestUtils.setField(e,"id",id);e.setRegionalOffice(headOffice);return e;}
 private PostMaster post(long id,String code,Designation d){PostMaster p=new PostMaster(code,code,department,d,true);ReflectionTestUtils.setField(p,"id",id);p.setRegionalOffice(headOffice);return p;}
 private PostIncumbency inc(PostMaster p,Employee e){PostIncumbency i=new PostIncumbency(p,e,AssignmentType.SUBSTANTIVE,LocalDate.of(2020,1,1));return i;}
 private FunctionalRoleMaster role(String code){FunctionalRoleMaster r=new FunctionalRoleMaster(code,code,RoleCategory.FUNCTIONAL);ReflectionTestUtils.setField(r,"id",UUID.randomUUID());return r;}
 private EmployeeFunctionalRoleAssignment assignment(FunctionalRoleMaster r,Employee e,RegionalOffice office){EmployeeFunctionalRoleAssignment a=new EmployeeFunctionalRoleAssignment(r,e,"ORDER",date.minusYears(1),date.minusYears(1));a.setOffice(office);return a;}
 private LeaveSanctionRule rule(String code,int priority,FunctionalRoleMaster authority,Department dep,Integer from,Integer to,String scope){LeaveSanctionRule r=new LeaveSanctionRule();ReflectionTestUtils.setField(r,"id",Math.abs((long)code.hashCode())+1);ReflectionTestUtils.setField(r,"ruleCode",code);ReflectionTestUtils.setField(r,"description",code);ReflectionTestUtils.setField(r,"officeCategory","HEAD_OFFICE");ReflectionTestUtils.setField(r,"department",dep);ReflectionTestUtils.setField(r,"designationLevelFrom",from);ReflectionTestUtils.setField(r,"designationLevelTo",to);ReflectionTestUtils.setField(r,"authorityResolverType","FIXED_FUNCTIONAL_ROLE");ReflectionTestUtils.setField(r,"sanctionFunctionalRole",authority);ReflectionTestUtils.setField(r,"authorityScopeMode",scope);ReflectionTestUtils.setField(r,"priority",priority);ReflectionTestUtils.setField(r,"effectiveFrom",LocalDate.of(2026,6,2));ReflectionTestUtils.setField(r,"sourceReference","JCI/MD/CIR/2026-27/01");ReflectionTestUtils.setField(r,"version",1);return r;}
}
