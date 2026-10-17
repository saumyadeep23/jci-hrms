package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MovementApprovalDto;
import in.gov.jci.hrms.dto.MovementSubmitDto;
import in.gov.jci.hrms.entity.PostMovementType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;

/** Small Release-10 orchestration layer. Seat ownership and occupancy stay in Post Management/POST-07. */
@Service
@Transactional(readOnly=true)
public class RecruitmentService {
 private final JdbcTemplate jdbc; private final PostMovementService movements; private final ObjectMapper objectMapper;
 public RecruitmentService(JdbcTemplate jdbc, PostMovementService movements, ObjectMapper objectMapper){this.jdbc=jdbc;this.movements=movements;this.objectMapper=objectMapper;}

 @Transactional public Map<String,Object> create(Map<String,Object> in,String actor){
  String mode=String.valueOf(in.getOrDefault("mode","EXISTING_SEAT")); LocalDate on=LocalDate.parse(String.valueOf(in.get("businessDate")));
  Long post=number(in.get("postId")), group=number(in.get("sanctionedGroupId")), creationRequest=number(in.get("postCreationRequestId"));
  if (!Set.of("EXISTING_SEAT","NEW_SEAT").contains(mode)) fail("INVALID_MODE");
  if ("NEW_SEAT".equals(mode) && creationRequest==null) fail("POST_MANAGEMENT_REQUEST_REQUIRED");
  Map<String,Object> evidence=preview(post,group,on.toString());
  if ("EXISTING_SEAT".equals(mode) && !Boolean.TRUE.equals(evidence.get("eligible"))) fail(String.valueOf(evidence.get("reasonCode")));
  if ("NEW_SEAT".equals(mode) && !Boolean.TRUE.equals(evidence.get("eligible"))) fail(String.valueOf(evidence.get("reasonCode")));
  UUID id=UUID.randomUUID(); String no="REC-"+on.getYear()+"-"+id.toString().substring(0,8).toUpperCase(Locale.ROOT);
  jdbc.update("insert into recruitment_requisitions(id,requisition_number,mode,requested_post_id,sanctioned_group_id,controlled_post_request_id,business_date,snapshot_json,created_by) values(?,?,?,?,?,?,?,cast(? as jsonb),?)",id,no,mode,post,group,creationRequest,Date.valueOf(on),json(evidence),actor);
  audit(id,null,"DRAFTED",actor,null,null,evidence); return requisition(id);
 }
 @Transactional public Map<String,Object> submit(UUID id,String actor){
  Map<String,Object> r=lockedReq(id); require("DRAFT",r); jdbc.update("update recruitment_requisitions set status='SUBMITTED',submitted_by=?,submitted_at=now(),version=version+1 where id=?",actor,id); audit(id,null,"SUBMITTED",actor,null,null,Map.of()); return requisition(id);
 }
 @Transactional public Map<String,Object> approve(UUID id,Map<String,Object> in,String actor){
  Map<String,Object> r=lockedReq(id); require("SUBMITTED",r); if(actor.equals(r.get("submitted_by"))) fail("SELF_APPROVAL_DENIED");
  Long approvedPost=number(in.get("approvedPostId")); Long post=((Number)r.get("requested_post_id"))==null?null:((Number)r.get("requested_post_id")).longValue();
  if("NEW_SEAT".equals(r.get("mode"))){
   if(approvedPost==null) fail("POST_MANAGEMENT_APPROVAL_REQUIRED");
   Long requestId=((Number)r.get("controlled_post_request_id")).longValue();
   List<Map<String,Object>> controlled=jdbc.queryForList("select status,target_post_id from post_creation_requests where id=?",requestId);
   if(controlled.isEmpty() || !"APPROVED".equals(controlled.get(0).get("status"))) fail("POST_MANAGEMENT_APPROVAL_REQUIRED");
   Object target=controlled.get(0).get("target_post_id"); if(target==null || ((Number)target).longValue()!=approvedPost) fail("POST_MANAGEMENT_SEAT_MISMATCH"); post=approvedPost;
  }
  Map<String,Object> p=preview(post, ((Number)r.get("sanctioned_group_id"))==null?null:((Number)r.get("sanctioned_group_id")).longValue(), String.valueOf(r.get("business_date")));
  if(!Boolean.TRUE.equals(p.get("eligible"))) fail(String.valueOf(p.get("reasonCode")));
  jdbc.update("update recruitment_requisitions set status='APPROVED',approved_post_id=?,approved_by=?,approved_at=now(),failure_code=null,failure_detail=null,version=version+1 where id=?",post,actor,id);
  audit(id,null,"APPROVED",actor,null,null,p); return requisition(id);
 }
 @Transactional public Map<String,Object> appoint(Map<String,Object> in,String actor){
  UUID req=UUID.fromString(String.valueOf(in.get("requisitionId"))); Map<String,Object> r=lockedReq(req); require("APPROVED",r);
  if(actor.equals(r.get("created_by"))) fail("SELF_APPOINTMENT_APPROVAL_DENIED"); Long candidate=number(in.get("candidateEmployeeId")); Long post=((Number)r.get("approved_post_id")).longValue();
  LocalDate expiry=LocalDate.parse(String.valueOf(in.get("expiresOn"))); if(!expiry.isAfter(LocalDate.now())) fail("APPOINTMENT_EXPIRED"); UUID id=UUID.randomUUID();
  jdbc.update("insert into recruitment_appointments(id,requisition_id,candidate_employee_id,selected_post_id,appointment_reference,expires_on,created_by,approved_by,approved_at) values(?,?,?,?,?,?,?, ?,now())",id,req,candidate,post,String.valueOf(in.get("appointmentReference")),Date.valueOf(expiry),String.valueOf(r.get("created_by")),actor);
  audit(req,id,"APPOINTED",actor,null,null,Map.of("postId",post,"candidateEmployeeId",candidate)); return appointment(id);
 }
 @Transactional public Map<String,Object> join(UUID id,String key,String actor){
  Map<String,Object> a=jdbc.queryForMap("select * from recruitment_appointments where id=? for update",id); require("APPROVED",a); if(Date.valueOf(LocalDate.now()).after((Date)a.get("expires_on"))) fail("APPOINTMENT_EXPIRED");
  if(a.get("joining_movement_request_id")!=null) return appointment(id); Long emp=((Number)a.get("candidate_employee_id")).longValue(), post=((Number)a.get("selected_post_id")).longValue();
  Map<String,Object> p=preview(post,null,LocalDate.now().toString()); if(!Boolean.TRUE.equals(p.get("eligible"))) fail(String.valueOf(p.get("reasonCode")));
  var draft=movements.createDraft(PostMovementType.JOINING_POSTING,emp,null,post,String.valueOf(a.get("created_by")));
  var submitted=movements.submit(draft.id(),new MovementSubmitDto(PostMovementType.JOINING_POSTING,emp,null,post,LocalDate.now(),String.valueOf(a.get("appointment_reference")),LocalDate.now(),"Recruitment appointment","Release 10 joining"),String.valueOf(a.get("created_by")));
  var effective=movements.approve(submitted.id(),new MovementApprovalDto(submitted.version(),"Release 10 joining"),actor);
  jdbc.update("update recruitment_appointments set status='JOINED',joining_movement_request_id=?,joining_idempotency_key=?,joined_at=now() where id=?",effective.id(),key,id); audit((UUID)a.get("requisition_id"),id,"JOINED",actor,key,null,Map.of("movementRequestId",effective.id())); return appointment(id);
 }
 public Map<String,Object> preview(Long postId,Long groupId,String businessDate){
  LocalDate on=LocalDate.parse(businessDate); if(postId!=null){
   List<Map<String,Object>> rows=jdbc.queryForList("select p.id,p.vacancy_status,p.active,p.operational_reporting_post_id,p.administrative_reporting_post_id, (select count(*) from post_scale_group_assignments a where a.post_id=p.id and a.effective_date<=? and (a.effective_end_date is null or a.effective_end_date>=?)) mappings from post_master p where p.id=? and p.deleted_at is null",Date.valueOf(on),Date.valueOf(on),postId);
   if(rows.isEmpty()) return result(false,"MISSING_SEAT"); Map<String,Object> p=rows.get(0); if(!Boolean.TRUE.equals(p.get("active")))return result(false,"ABOLISHED_SEAT"); String s=String.valueOf(p.get("vacancy_status")); if("OCCUPIED".equals(s))return result(false,"OCCUPIED_SEAT"); if("FROZEN".equals(s))return result(false,"FROZEN_SEAT"); if("ABOLISHED".equals(s))return result(false,"ABOLISHED_SEAT"); if("RESERVED_FOR_PROMOTION".equals(s))return result(false,"RESERVED_FOR_PROMOTION"); if(!"VACANT".equals(s))return result(false,"DRIFTED_SEAT"); if(((Number)p.get("mappings")).intValue()!=1)return result(false,((Number)p.get("mappings")).intValue()==0?"INVALID_GROUP":"AMBIGUOUS_SEAT_FACTS"); if(p.get("operational_reporting_post_id")==null||p.get("administrative_reporting_post_id")==null)return result(false,"INVALID_HIERARCHY"); return result(true,"ELIGIBLE");
  }
  if(groupId==null)return result(false,"MISSING_GROUP"); List<Map<String,Object>> g=jdbc.queryForList("select g.id,g.status,g.effective_from,g.sanctioned_number,count(a.id) seats from sanctioned_scale_groups g left join post_scale_group_assignments a on a.group_id=g.id and a.effective_date<=? and (a.effective_end_date is null or a.effective_end_date>=?) where g.id=? and g.deleted_at is null group by g.id",Date.valueOf(on),Date.valueOf(on),groupId); if(g.isEmpty())return result(false,"INVALID_GROUP"); Map<String,Object>x=g.get(0); if(!"ACTIVE".equals(x.get("status"))||((Date)x.get("effective_from")).toLocalDate().isAfter(on))return result(false,"INVALID_GROUP"); return ((Number)x.get("seats")).intValue()>=((Number)x.get("sanctioned_number")).intValue()?result(false,"NO_CAPACITY"):result(true,"ELIGIBLE");
 }
 public Object timeline(UUID id){return jdbc.queryForList("select action_code,actor,actor_role,correlation_key,reason_code,evidence_json,created_at from recruitment_audit_events where requisition_id=? order by id",id);}
 private Map<String,Object> requisition(UUID id){return jdbc.queryForMap("select * from recruitment_requisitions where id=?",id);} private Map<String,Object> appointment(UUID id){return jdbc.queryForMap("select * from recruitment_appointments where id=?",id);} private Map<String,Object> lockedReq(UUID id){return jdbc.queryForMap("select * from recruitment_requisitions where id=? for update",id);}
 private void audit(UUID r,UUID a,String action,String actor,String key,String reason,Map<String,Object> e){jdbc.update("insert into recruitment_audit_events(requisition_id,appointment_id,action_code,actor,correlation_key,reason_code,evidence_json) values(?,?,?,?,?,?,cast(? as jsonb))",r,a,action,actor,key,reason,json(e));}
 private static Long number(Object v){return v instanceof Number n?n.longValue():v==null?null:Long.valueOf(v.toString());} private static Map<String,Object> result(boolean ok,String reason){return new LinkedHashMap<>(Map.of("eligible",ok,"reasonCode",reason));} private static void fail(String code){throw new BusinessRuleViolationException(code);} private static void require(String expected,Map<String,Object> row){if(!expected.equals(row.get("status")))fail("INVALID_STATE");} private String json(Map<String,Object>x){try{return objectMapper.writeValueAsString(x);}catch(Exception e){throw new IllegalStateException("Recruitment audit snapshot cannot be serialized",e);}}
}
