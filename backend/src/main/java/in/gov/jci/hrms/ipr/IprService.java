package in.gov.jci.hrms.ipr;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.SecurityUtils;
import jakarta.validation.Validator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Timestamp;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import static in.gov.jci.hrms.ipr.IprModels.*;

@Service
@Transactional
public class IprService {
    static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Validator validator;
    private final RbacSecurity rbac;
    private final Clock clock;
    @org.springframework.beans.factory.annotation.Autowired
    public IprService(JdbcTemplate jdbc, ObjectMapper json, Validator validator, RbacSecurity rbac) {
        this(jdbc,json,validator,rbac,Clock.systemUTC());
    }
    IprService(JdbcTemplate jdbc, ObjectMapper json, Validator validator, RbacSecurity rbac, Clock clock) {
        this.jdbc=jdbc; this.json=json; this.validator=validator; this.rbac=rbac; this.clock=clock;
    }
    long actor(Authentication a) {
        Long id=SecurityUtils.currentEmployeeId(a);
        if(id==null) throw new AccessDeniedException("Employee account required");
        return id;
    }
    void requireGlobal(Authentication a,String permission) {
        if(!rbac.hasPermissionAllJci(a,permission)) throw new AccessDeniedException("Organisation-wide IPR permission required");
    }
    public List<Map<String,Object>> cycles(Authentication a) {
        return jdbc.queryForList("""
            SELECT c.reporting_year AS "reportingYear",c.deadline,c.notified_at AS "notifiedAt"
            FROM ipr_cycles c WHERE EXISTS(SELECT 1 FROM ipr_cycle_employees e
            WHERE e.reporting_year=c.reporting_year AND e.employee_id=?) ORDER BY c.reporting_year DESC
            """,actor(a));
    }
    public List<Map<String,Object>> adminCycles(Authentication a) {
        requireGlobal(a,"IPR_COLLECTION_MANAGE");
        return jdbc.queryForList("SELECT reporting_year AS \"reportingYear\",deadline,email_subject AS \"emailSubject\",email_body AS \"emailBody\",notified_at AS \"notifiedAt\" FROM ipr_cycles ORDER BY reporting_year DESC");
    }
    public void createCycle(Authentication a,CycleRequest c) {
        requireGlobal(a,"IPR_COLLECTION_MANAGE");
        if(!c.deadline().isAfter(clock.instant())) fail("Submission deadline must be in the future");
        if(c.reportingYear()>LocalDate.now(clock.withZone(IST)).getYear()) fail("Reporting year cannot be in the future");
        if(!c.emailBody().contains("{year}") || !c.emailBody().contains("{deadline}")) fail("Email body must contain {year} and {deadline}");
        int inserted=jdbc.update("INSERT INTO ipr_cycles(reporting_year,deadline,email_subject,email_body,created_by) VALUES(?,?,?,?,?) ON CONFLICT DO NOTHING",
                c.reportingYear(),Timestamp.from(c.deadline()),c.emailSubject(),c.emailBody(),actor(a));
        if(inserted==0) throw new MasterDataConflictException("An IPR collection already exists for this reporting year");
        jdbc.update("""
            INSERT INTO ipr_cycle_employees(reporting_year,employee_id)
            SELECT ?,id FROM employees WHERE deleted_at IS NULL AND status='ACTIVE' AND data_classification='GENUINE'
            """,c.reportingYear());
    }
    public void notifyCycle(Authentication a,int year) {
        requireGlobal(a,"IPR_COLLECTION_MANAGE");
        Map<String,Object> c=cycle(year,true);
        if(c.get("notified_at")!=null) throw new MasterDataConflictException("Collection email has already been queued");
        open(c);
        String deadline=instant(c.get("deadline")).atZone(IST).format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm 'IST'"));
        jdbc.update("""
            INSERT INTO ipr_email_queue(dedup_key,employee_id,recipient,subject,body,status)
            SELECT 'cycle:'||ce.reporting_year||':'||ce.employee_id,ce.employee_id,NULLIF(TRIM(COALESCE(NULLIF(TRIM(e.official_email),''),e.personal_email)),''),?,?,
              CASE WHEN COALESCE(NULLIF(TRIM(e.official_email),''),NULLIF(TRIM(e.personal_email),'')) IS NULL THEN 'NO_ADDRESS' ELSE 'PENDING' END
            FROM ipr_cycle_employees ce JOIN employees e ON e.id=ce.employee_id WHERE ce.reporting_year=?
            ON CONFLICT(dedup_key) DO NOTHING
            """,c.get("email_subject").toString().replace("{year}",""+year),
                c.get("email_body").toString().replace("{year}",""+year).replace("{deadline}",deadline),year);
        jdbc.update("UPDATE ipr_cycles SET notified_at=? WHERE reporting_year=?",Timestamp.from(clock.instant()),year);
    }
    Map<String,Object> cycle(int year,boolean lock) {
        var rows=jdbc.queryForList("SELECT * FROM ipr_cycles WHERE reporting_year=?"+(lock?" FOR UPDATE":" FOR SHARE"),year);
        if(rows.isEmpty()) fail("No IPR collection exists for this reporting year");
        return rows.getFirst();
    }
    void open(Map<String,Object> c) {
        if(clock.instant().isAfter(instant(c.get("deadline")))) fail("The IPR submission deadline has passed");
    }
    public Map<String,Object> profile(Authentication a) { return profile(actor(a)); }
    Map<String,Object> profile(long employee) {
        var rows=jdbc.queryForList("""
            SELECT e.id AS "employeeId",e.employee_code AS "employeeCode",e.full_name AS name,
             d.title AS designation,dept.name AS department,COALESCE(pc.dpc_name,ro.ro_name) AS posting,
             e.date_of_birth AS "dateOfBirth",e.date_of_joining AS "dateOfJoining",e.marital_status AS "maritalStatus",
             f.spouse_name AS "spouseName",f.spouse_dob AS "spouseDob",
             to_jsonb(f)->>'spouse_public_position' AS "spousePublicPosition",
             to_jsonb(f)->>'spouse_separate_return' AS "spouseSeparateReturn"
            FROM employees e LEFT JOIN designations d ON d.id=e.designation_id
             LEFT JOIN departments dept ON dept.id=e.department_id LEFT JOIN ro_master ro ON ro.id=e.ro_id
             LEFT JOIN dpc_master pc ON pc.id=e.dpc_id
             LEFT JOIN employee_family_details f ON f.employee_id=e.id WHERE e.id=? AND e.deleted_at IS NULL
            """,employee);
        if(rows.isEmpty()) fail("Employee HR record not found");
        var p=rows.getFirst();
        p.put("dependents",jdbc.queryForList("""
            SELECT id,name,relationship,date_of_birth AS "dateOfBirth",to_jsonb(d)->>'public_position' AS "publicPosition",
             to_jsonb(d)->>'separate_return' AS "separateReturn" FROM employee_dependents d
            WHERE employee_id=? AND deleted_at IS NULL AND is_dependent=TRUE AND relationship IN ('SON','DAUGHTER') ORDER BY id
            """,employee));
        return p;
    }
    public List<Map<String,Object>> history(Authentication a) {
        return jdbc.queryForList("""
            SELECT c.reporting_year AS "reportingYear",c.deadline,r.id,r.version,r.revision,
            r.submitted_at AS "submittedAt",r.last_submitted_at AS "lastSubmittedAt",r.updated_at AS "updatedAt",
            CASE WHEN r.submitted_at IS NOT NULL THEN 'SUBMITTED' WHEN c.deadline<CURRENT_TIMESTAMP THEN 'DEFAULTED'
            WHEN r.id IS NOT NULL THEN 'DRAFT' ELSE 'PENDING' END AS status
            FROM ipr_cycle_employees ce JOIN ipr_cycles c ON c.reporting_year=ce.reporting_year
            LEFT JOIN ipr_returns r ON r.reporting_year=ce.reporting_year AND r.employee_id=ce.employee_id
            WHERE ce.employee_id=? ORDER BY c.reporting_year DESC
            """,actor(a));
    }
    public Map<String,Object> draft(Authentication a,int year) {
        long employee=actor(a);
        var c=cycle(year,false);
        if(Boolean.FALSE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM ipr_cycle_employees WHERE reporting_year=? AND employee_id=?)",Boolean.class,year,employee)))
            throw new AccessDeniedException("Employee is outside this annual collection");
        var rows=jdbc.queryForList("SELECT * FROM ipr_returns WHERE reporting_year=? AND employee_id=?",year,employee);
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("deadline",c.get("deadline")); result.put("editable",!clock.instant().isAfter(instant(c.get("deadline"))));
        result.put("profile",profile(employee)); result.put("reportingYear",year);
        if(rows.isEmpty()) { result.put("version",0); result.put("revision",0); result.put("form",new Form(false,List.of(),false,false,List.of(),false,List.of())); }
        else { var r=rows.getFirst(); result.put("id",r.get("id")); result.put("version",r.get("version")); result.put("revision",r.get("revision"));
            result.put("submittedAt",r.get("submitted_at")); result.put("updatedAt",r.get("updated_at")); result.put("form",parse(r.get("draft_data"))); }
        return result;
    }
    public Map<String,Object> save(Authentication a,int year,SaveRequest request,String action) {
        long employee=actor(a); var c=cycle(year,false); open(c);
        if(Boolean.FALSE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM ipr_cycle_employees WHERE reporting_year=? AND employee_id=?)",Boolean.class,year,employee)))
            throw new AccessDeniedException("Employee is outside this annual collection");
        if(request.form().properties()==null || request.form().properties().size()>100 || request.form().properties().stream().anyMatch(Objects::isNull)) fail("Up to 100 non-empty property entries are allowed");
        if(request.form().movableAssets()==null || request.form().movableAssets().size()>200 || request.form().movableAssets().stream().anyMatch(Objects::isNull)) fail("Up to 200 non-empty movable asset entries are allowed");
        if(request.form().liabilities()==null || request.form().liabilities().size()>100 || request.form().liabilities().stream().anyMatch(Objects::isNull)) fail("Up to 100 non-empty liability entries are allowed");
        String payload=encode(request.form()); if(payload.length()>300000) fail("Return exceeds permitted size");
        jdbc.update("INSERT INTO ipr_returns(reporting_year,employee_id) VALUES(?,?) ON CONFLICT DO NOTHING",year,employee);
        var r=jdbc.queryForMap("SELECT * FROM ipr_returns WHERE reporting_year=? AND employee_id=? FOR UPDATE",year,employee);
        if(((Number)r.get("version")).longValue()!=request.version()) throw new MasterDataConflictException("This IPR changed in another session. Reload before saving.");
        if(!Set.of("draft","submit","amend").contains(action)) fail("Invalid IPR action");
        if(action.equals("submit") && r.get("submitted_at")!=null) throw new MasterDataConflictException("Annual IPR already submitted. Use Submit amendment.");
        if(action.equals("amend") && r.get("submitted_at")==null) fail("Submit the original return first");
        if(!action.equals("draft")) {
            var snapshot=profile(employee); validate(request.form(),year,snapshot);
            int revision=((Number)r.get("revision")).intValue()+1;
            jdbc.update("INSERT INTO ipr_revisions(return_id,revision,data,hr_snapshot,submitted_at) VALUES(?,?,?::jsonb,?::jsonb,?)",
                    r.get("id"),revision,payload,encode(snapshot),Timestamp.from(clock.instant()));
            jdbc.update("UPDATE ipr_returns SET revision=?,submitted_at=COALESCE(submitted_at,?),last_submitted_at=? WHERE id=?",
                    revision,Timestamp.from(clock.instant()),Timestamp.from(clock.instant()),r.get("id"));
            if(revision==1) queueReceipt(employee,year,((Number)r.get("id")).longValue());
        }
        jdbc.update("UPDATE ipr_returns SET draft_data=?::jsonb,version=version+1,updated_at=? WHERE id=?",payload,Timestamp.from(clock.instant()),r.get("id"));
        return draft(a,year);
    }
    void validate(Form form,int year,Map<String,Object> snapshot) {
        var violations=validator.validate(form);
        if(!violations.isEmpty()) fail(violations.stream().map(v->v.getPropertyPath()+": "+v.getMessage()).sorted().findFirst().orElse("Invalid return"));
        if(!form.declaration()) fail("Accept the declaration before submitting");
        if(form.nilReturn()!=form.properties().isEmpty()) fail("Declare Nil only when no immovable property is held");
        if(form.nilMovables()!=form.movableAssets().isEmpty()) fail("Declare movable assets or explicitly select Nil movable assets");
        if(form.nilLiabilities()!=form.liabilities().isEmpty()) fail("Declare liabilities or explicitly select Nil liabilities");
        Set<String> owners=new HashSet<>(Set.of("SELF"));
        if(snapshot.get("spouseName")!=null && !snapshot.get("spouseName").toString().isBlank()) owners.add("SPOUSE");
        for(Object d:(List<?>)snapshot.get("dependents")) owners.add("DEPENDENT:"+((Map<?,?>)d).get("id"));
        Set<String> ids=new HashSet<>(); Set<String> signatures=new HashSet<>();
        for(Property p:form.properties()) {
            try { UUID.fromString(p.id()); } catch(RuntimeException ex) { fail("Invalid property identity"); }
            if(!ids.add(p.id())) fail("Duplicate property identity");
            if(!owners.contains(p.ownerKey())) fail("Property owner must be selected from current HR records");
            if(p.acquiredOn().isAfter(LocalDate.of(year,12,31))) fail("Acquisition date falls after the reporting year");
            if(!Set.of("HOUSE","FLAT","LAND","COMMERCIAL","OTHER").contains(p.type())) fail("Invalid property type");
            if(!Set.of("PURCHASE","INHERITANCE","GIFT","LEASE","MORTGAGE","OTHER").contains(p.acquisitionMode())) fail("Invalid acquisition mode");
            if(p.presentValue()==null && (p.valuationNote()==null || p.valuationNote().isBlank())) fail("Enter present value or explain why it is unavailable");
            String signature=(p.address()+"|"+p.description()+"|"+p.ownerKey()).trim().toLowerCase(Locale.ROOT);
            if(!signatures.add(signature)) fail("Duplicate property entry; review address, description and owner");
        }
        for(MovableAsset asset:form.movableAssets()) {
            identity(asset.id(),ids);
            if(!owners.contains(asset.ownerKey())) fail("Movable asset owner must be selected from current HR records");
            if(!Set.of("CASH","BANK_DEPOSIT","BONDS_SHARES_FUNDS","POSTAL_INSURANCE","PF_NPS","PERSONAL_ADVANCE","VEHICLE","JEWELLERY","BULLION","OTHER").contains(asset.category())) fail("Invalid movable asset category");
            if(asset.investmentDate()!=null && asset.investmentDate().isAfter(LocalDate.of(year,12,31))) fail("Investment date falls after the reporting year");
            if(asset.purchaseYear()!=null && asset.purchaseYear()>year) fail("Purchase year falls after the reporting year");
            if(Set.of("BANK_DEPOSIT","BONDS_SHARES_FUNDS","POSTAL_INSURANCE","PF_NPS","PERSONAL_ADVANCE").contains(asset.category()) && (asset.institution()==null || asset.institution().isBlank())) fail("Specify the institution, company or debtor for this movable asset");
            if(Set.of("BANK_DEPOSIT","POSTAL_INSURANCE").contains(asset.category()) && (asset.investmentDate()==null || asset.scheme()==null || asset.scheme().isBlank() || asset.branch()==null || asset.branch().isBlank())) fail("Deposit / investment date, scheme and branch are required");
            if(asset.category().equals("VEHICLE") && (asset.registrationNumber()==null || asset.registrationNumber().isBlank() || asset.purchaseYear()==null)) fail("Vehicle registration number and purchase year are required");
            if(Set.of("JEWELLERY","BULLION").contains(asset.category()) && (asset.weight()==null || asset.weight().isBlank())) fail("Specify jewellery / bullion weight with unit");
        }
        for(Liability liability:form.liabilities()) {
            identity(liability.id(),ids);
            if(!owners.contains(liability.debtorKey())) fail("Debtor must be selected from current HR records");
            if(liability.incurredOn().isAfter(LocalDate.of(year,12,31))) fail("Liability date falls after the reporting year");
        }
    }
    static void identity(String id,Set<String> ids) {
        try { UUID.fromString(id); } catch(RuntimeException ex) { fail("Invalid asset / liability identity"); }
        if(!ids.add(id)) fail("Duplicate asset / liability identity");
    }
    void queueReceipt(long employee,int year,long id) {
        String date=clock.instant().atZone(IST).format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss 'IST'"));
        String body="Your IPR for the year "+year+" has been received in the HRMS on "+date+".\n\nThis is for your information and record.";
        jdbc.update("""
            INSERT INTO ipr_email_queue(dedup_key,employee_id,recipient,subject,body,status)
            SELECT ?,id,COALESCE(NULLIF(TRIM(official_email),''),NULLIF(TRIM(personal_email),'')),?,?,
             CASE WHEN COALESCE(NULLIF(TRIM(official_email),''),NULLIF(TRIM(personal_email),'')) IS NULL THEN 'NO_ADDRESS' ELSE 'PENDING' END
            FROM employees WHERE id=? ON CONFLICT(dedup_key) DO NOTHING
            ""","receipt:"+id,"IPR "+year+" — Acknowledgement of receipt",body,employee);
    }
    public List<Map<String,Object>> revisions(Authentication a,long id) {
        owned(a,id);
        return jdbc.queryForList("SELECT revision,submitted_at AS \"submittedAt\" FROM ipr_revisions WHERE return_id=? ORDER BY revision DESC",id);
    }
    Map<String,Object> owned(Authentication a,long id) {
        var rows=jdbc.queryForList("SELECT * FROM ipr_returns WHERE id=? AND employee_id=?",id,actor(a));
        if(rows.isEmpty()) throw new AccessDeniedException("Only your own IPR history is available here");
        return rows.getFirst();
    }
    public List<Map<String,Object>> access(Authentication a,long id) {
        owned(a,id);
        return jdbc.queryForList("SELECT actor_name AS name,actor_designation AS designation,actor_roles AS roles,action,revision,accessed_at AS \"accessedAt\" FROM ipr_access_log WHERE return_id=? ORDER BY accessed_at DESC,id DESC",id);
    }
    public Map<String,Object> submitted(Authentication a,long id,Integer revision,String action) {
        var rows=jdbc.queryForList("SELECT * FROM ipr_returns WHERE id=? AND submitted_at IS NOT NULL",id);
        if(rows.isEmpty()) fail("Submitted IPR not found");
        var r=rows.getFirst(); long owner=((Number)r.get("employee_id")).longValue();
        if(owner!=actor(a)) {
            requireGlobal(a,"IPR_ANALYTICS_VIEW");
        }
        int rev=revision==null?((Number)r.get("revision")).intValue():revision;
        var versions=jdbc.queryForList("SELECT * FROM ipr_revisions WHERE return_id=? AND revision=?",id,rev);
        if(versions.isEmpty()) fail("Submitted version not found");
        var v=versions.getFirst(); var p=profile(actor(a));
        String roles=String.join(", ",jdbc.queryForList("SELECT DISTINCT ura.role_code FROM user_role_assignments ura JOIN application_users u ON u.id=ura.user_id WHERE u.employee_id=? AND ura.revoked_at IS NULL ORDER BY ura.role_code",String.class,actor(a)));
        jdbc.update("INSERT INTO ipr_access_log(return_id,revision,actor_employee_id,actor_name,actor_designation,actor_roles,action,accessed_at) VALUES(?,?,?,?,?,?,?,?)",
                id,rev,actor(a),p.get("name"),p.get("designation"),roles,action,Timestamp.from(clock.instant()));
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("id",id); result.put("reportingYear",r.get("reporting_year")); result.put("revision",rev);
        result.put("reference","IPR/"+r.get("reporting_year")+"/"+id); result.put("submittedAt",v.get("submitted_at"));
        result.put("firstSubmittedAt",r.get("submitted_at")); result.put("form",parse(v.get("data"))); result.put("profile",parse(v.get("hr_snapshot")));
        return result;
    }
    public List<Map<String,Object>> compliance(Authentication a,int year) {
        requireGlobal(a,"IPR_COLLECTION_MANAGE");
        return jdbc.queryForList("""
            SELECT e.id AS "employeeId",e.employee_code AS "employeeCode",e.full_name AS name,d.name AS department,
             COALESCE(pc.dpc_name,ro.ro_name) AS posting,r.id AS "returnId",r.revision,r.submitted_at AS "submittedAt",
             CASE WHEN r.submitted_at IS NOT NULL THEN 'SUBMITTED' WHEN c.deadline<CURRENT_TIMESTAMP THEN 'DEFAULTED'
              WHEN r.id IS NOT NULL THEN 'DRAFT' ELSE 'PENDING' END AS status
            FROM ipr_cycle_employees ce JOIN ipr_cycles c ON c.reporting_year=ce.reporting_year JOIN employees e ON e.id=ce.employee_id
             LEFT JOIN departments d ON d.id=e.department_id LEFT JOIN ro_master ro ON ro.id=e.ro_id
             LEFT JOIN dpc_master pc ON pc.id=e.dpc_id
             LEFT JOIN ipr_returns r ON r.reporting_year=ce.reporting_year AND r.employee_id=ce.employee_id
            WHERE ce.reporting_year=? ORDER BY e.employee_code
            """,year);
    }
    public List<Map<String,Object>> analyticsDirectory(Authentication a) {
        requireGlobal(a,"IPR_ANALYTICS_VIEW");
        // Metadata only. No property data is returned by directory/search requests.
        return jdbc.queryForList("""
            SELECT r.id,r.employee_id AS "employeeId",e.employee_code AS "employeeCode",e.full_name AS name,
             r.reporting_year AS "reportingYear",r.revision,r.last_submitted_at AS "submittedAt",d.name AS department,
             COALESCE(pc.dpc_name,ro.ro_name) AS posting
            FROM ipr_returns r JOIN employees e ON e.id=r.employee_id LEFT JOIN departments d ON d.id=e.department_id
             LEFT JOIN ro_master ro ON ro.id=e.ro_id LEFT JOIN dpc_master pc ON pc.id=e.dpc_id
            WHERE r.submitted_at IS NOT NULL ORDER BY e.employee_code,r.reporting_year DESC
            """);
    }
    public List<Map<String,Object>> complianceTrends(Authentication a) {
        requireGlobal(a,"IPR_ANALYTICS_VIEW");
        return jdbc.queryForList("""
            SELECT c.reporting_year AS "reportingYear",COUNT(ce.employee_id) AS total,
             COUNT(r.id) FILTER(WHERE r.submitted_at IS NOT NULL) AS submitted,
             COUNT(ce.employee_id) FILTER(WHERE r.submitted_at IS NULL AND c.deadline<CURRENT_TIMESTAMP) AS defaulted
            FROM ipr_cycles c LEFT JOIN ipr_cycle_employees ce ON ce.reporting_year=c.reporting_year
             LEFT JOIN ipr_returns r ON r.reporting_year=ce.reporting_year AND r.employee_id=ce.employee_id
            GROUP BY c.reporting_year,c.deadline ORDER BY c.reporting_year DESC
            """);
    }
    public List<Map<String,Object>> mailStatus(Authentication a) {
        requireGlobal(a,"IPR_COLLECTION_MANAGE");
        return jdbc.queryForList("SELECT status,COUNT(*) AS count FROM ipr_email_queue GROUP BY status ORDER BY status");
    }
    public void retryMail(Authentication a) {
        requireGlobal(a,"IPR_COLLECTION_MANAGE");
        jdbc.update("UPDATE ipr_email_queue SET status='PENDING',attempts=0,next_attempt_at=CURRENT_TIMESTAMP WHERE status='FAILED'");
        jdbc.update("""
            UPDATE ipr_email_queue q SET recipient=COALESCE(NULLIF(TRIM(e.official_email),''),NULLIF(TRIM(e.personal_email),'')),
             status='PENDING',attempts=0,next_attempt_at=CURRENT_TIMESTAMP FROM employees e
            WHERE q.employee_id=e.id AND q.status='NO_ADDRESS'
             AND COALESCE(NULLIF(TRIM(e.official_email),''),NULLIF(TRIM(e.personal_email),'')) IS NOT NULL
            """);
    }
    Map<String,Object> parse(Object value) {
        try { return json.readValue(value.toString(),json.getTypeFactory().constructMapType(LinkedHashMap.class,String.class,Object.class)); }
        catch(Exception ex) { throw new IllegalStateException("Could not read stored IPR",ex); }
    }
    String encode(Object value) { try { return json.writeValueAsString(value); } catch(Exception ex) { throw new IllegalStateException("Could not encode IPR",ex); } }
    static Instant instant(Object v) { return v instanceof Timestamp t?t.toInstant():((java.time.OffsetDateTime)v).toInstant(); }
    static void fail(String message) { throw new BusinessRuleViolationException(message); }
}
