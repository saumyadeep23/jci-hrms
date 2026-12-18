package in.gov.jci.hrms.ipr;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import in.gov.jci.hrms.exception.*;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.testsupport.TestDatabaseGuard;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.support.TransactionTemplate;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static in.gov.jci.hrms.ipr.IprModels.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real PostgreSQL proof of the new migration, queries, locks, revisions and audit invariants.
 * Each run creates a fresh schema inside an explicitly disposable database. No shared HRMS DB. */
@EnabledIfEnvironmentVariable(named="HRMS_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class IprWorkflowIT {
    JwtAuthenticationToken auth(long id) {return new JwtAuthenticationToken(Jwt.withTokenValue("test-"+id).header("alg","none").subject("employee-"+id).claim("employee_id",id).build());}
    @Test void annualWorkflowPreservesSubmittedEvidenceAndEnforcesAccessAndDeadline() throws Exception {
        String url=System.getenv("HRMS_TEST_DATABASE_URL");TestDatabaseGuard.verify(url);
        String user=System.getenv("HRMS_TEST_DATABASE_USER"),password=System.getenv("HRMS_TEST_DATABASE_PASSWORD");
        var base=new DriverManagerDataSource(url,user,password);
        String schema="ipr_case_"+UUID.randomUUID().toString().replace("-","");
        new JdbcTemplate(base).execute("CREATE SCHEMA "+schema);
        var ds=new DriverManagerDataSource(url+(url.contains("?")?"&":"?")+"currentSchema="+schema,user,password);
        var jdbc=new JdbcTemplate(ds);
        jdbc.execute("""
            CREATE TABLE employees(id BIGINT PRIMARY KEY,employee_code TEXT,full_name TEXT,official_email TEXT,personal_email TEXT,
              date_of_birth DATE,date_of_joining DATE,marital_status TEXT,designation_id BIGINT,department_id BIGINT,ro_id BIGINT,dpc_id BIGINT,
              status TEXT,deleted_at TIMESTAMPTZ,data_classification TEXT);
            CREATE TABLE designations(id BIGINT PRIMARY KEY,title TEXT);
            CREATE TABLE departments(id BIGINT PRIMARY KEY,name TEXT);
            CREATE TABLE ro_master(id BIGINT PRIMARY KEY,ro_name TEXT);
            CREATE TABLE dpc_master(id BIGINT PRIMARY KEY,dpc_name TEXT);
            CREATE TABLE employee_family_details(employee_id BIGINT,spouse_name TEXT,spouse_dob DATE);
            CREATE TABLE employee_dependents(id BIGINT PRIMARY KEY,employee_id BIGINT,name TEXT,relationship TEXT,date_of_birth DATE,is_dependent BOOLEAN,deleted_at TIMESTAMPTZ);
            CREATE TABLE roles(code VARCHAR(40) PRIMARY KEY,description TEXT,financial_authority BOOLEAN);
            CREATE TABLE permissions(code VARCHAR(60) PRIMARY KEY,description TEXT);
            CREATE TABLE role_permissions(role_code VARCHAR(40) REFERENCES roles(code),permission_code VARCHAR(60) REFERENCES permissions(code),PRIMARY KEY(role_code,permission_code));
            CREATE TABLE application_users(id BIGINT PRIMARY KEY,employee_id BIGINT);
            CREATE TABLE user_role_assignments(user_id BIGINT,role_code TEXT,revoked_at TIMESTAMPTZ);
            INSERT INTO roles VALUES('HR_ADMIN','HR',FALSE),('HR_ADMIN_PERS','Personnel',FALSE);
            INSERT INTO designations VALUES(1,'Manager'); INSERT INTO departments VALUES(1,'IT');
            INSERT INTO ro_master VALUES(1,'Head Office Kolkata');
            INSERT INTO employees(id,employee_code,full_name,official_email,designation_id,department_id,ro_id,status,data_classification)
             VALUES(1,'2820','Employee One','one@example.invalid',1,1,1,'ACTIVE','GENUINE'),
              (2,'2800','HR Reviewer','hr@example.invalid',1,1,1,'ACTIVE','GENUINE'),
              (3,'9999','Outside Collection','outside@example.invalid',1,1,1,'INACTIVE','GENUINE');
            INSERT INTO employee_family_details VALUES(1,'Spouse One','1990-01-01');
            INSERT INTO employee_dependents VALUES(5,1,'Child One','DAUGHTER','2020-01-01',TRUE,NULL);
            INSERT INTO application_users VALUES(1,1),(2,2),(3,3);
            INSERT INTO user_role_assignments VALUES(1,'USER',NULL),(2,'HR_ADMIN',NULL),(3,'USER',NULL);
            """);
        jdbc.execute(new ClassPathResource("db/migration/V294__ipr_annual_returns.sql").getContentAsString(StandardCharsets.UTF_8));
        var json=new ObjectMapper().findAndRegisterModules().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        var validator=Validation.buildDefaultValidatorFactory().getValidator();var rbac=mock(RbacSecurity.class);
        var employee=auth(1);var hr=auth(2);var outsider=auth(3);
        when(rbac.hasPermissionAllJci(hr,"IPR_COLLECTION_MANAGE")).thenReturn(true);
        when(rbac.hasPermissionAllJci(hr,"IPR_ANALYTICS_VIEW")).thenReturn(true);
        Instant now=Instant.parse("2026-01-30T12:00:00Z");
        var service=new IprService(jdbc,json,validator,rbac,Clock.fixed(now,ZoneOffset.UTC));
        var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        tx.executeWithoutResult(s->service.createCycle(hr,new CycleRequest(2025,now.plusSeconds(86400),"IPR {year}","Submit IPR {year} by {deadline}.")));
        assertThat(service.history(employee)).hasSize(1);
        assertThatThrownBy(()->tx.execute(s->service.draft(outsider,2025))).isInstanceOf(AccessDeniedException.class);
        tx.executeWithoutResult(s->service.notifyCycle(hr,2025));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ipr_email_queue",Integer.class)).isEqualTo(2);
        assertThatThrownBy(()->tx.executeWithoutResult(s->service.notifyCycle(hr,2025))).isInstanceOf(MasterDataConflictException.class);
        var nil=new Form(true,List.of(),true);
        var draft=tx.execute(s->service.save(employee,2025,new SaveRequest(0,nil),"draft"));
        assertThat(draft.get("version")).isEqualTo(1L);assertThat(draft.get("submittedAt")).isNull();
        var submitted=tx.execute(s->service.save(employee,2025,new SaveRequest(1,nil),"submit"));
        long id=((Number)submitted.get("id")).longValue();
        assertThat(submitted.get("revision")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT body FROM ipr_email_queue WHERE dedup_key=?",String.class,"receipt:"+id))
            .isEqualTo("Your IPR for the year 2025 has been received in the HRMS on 30-01-2026 17:30:00 IST.\n\nThis is for your information and record.");
        assertThatThrownBy(()->tx.execute(s->service.save(employee,2025,new SaveRequest(2,nil),"submit"))).isInstanceOf(MasterDataConflictException.class);
        assertThatThrownBy(()->tx.execute(s->service.save(employee,2025,new SaveRequest(1,nil),"draft"))).isInstanceOf(MasterDataConflictException.class);
        Property p=new Property(UUID.randomUUID().toString(),"HOUSE","House A","Address","Kolkata","West Bengal","SELF",new BigDecimal("100"),LocalDate.of(2020,1,1),"PURCHASE","Seller",new BigDecimal("500000"),"",BigDecimal.ZERO,"Savings","Permission","");
        var amended=tx.execute(s->service.save(employee,2025,new SaveRequest(2,new Form(false,List.of(p),true)),"amend"));
        assertThat(amended.get("revision")).isEqualTo(2);
        assertThat(service.revisions(employee,id)).hasSize(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ipr_email_queue WHERE dedup_key LIKE 'receipt:%'",Integer.class)).isEqualTo(1);
        // Saving a new draft never changes the officially submitted revision or PDF.
        tx.execute(s->service.save(employee,2025,new SaveRequest(3,nil),"draft"));
        var official=tx.execute(s->service.submitted(hr,id,null,"VIEW"));
        assertThat(((Map<?,?>)official.get("form")).get("nilReturn")).isEqualTo(false);
        assertThat(new IprPdfService().generate(official)).isNotEmpty();
        assertThat(service.access(employee,id)).hasSize(1).first().satisfies(row->assertThat(row).containsEntry("name","HR Reviewer").containsEntry("action","VIEW"));
        assertThatThrownBy(()->tx.execute(s->service.submitted(outsider,id,null,"VIEW"))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->service.access(hr,id)).isInstanceOf(AccessDeniedException.class);
        assertThat(service.compliance(hr,2025)).hasSize(2);
        assertThat(service.complianceTrends(hr)).hasSize(1);
        assertThat(service.analyticsDirectory(hr)).hasSize(1);
        assertThat(service.mailStatus(hr)).hasSize(1);
        jdbc.update("UPDATE ipr_email_queue SET status='NO_ADDRESS',recipient=NULL WHERE dedup_key=?","receipt:"+id);
        tx.executeWithoutResult(s->service.retryMail(hr));
        assertThat(jdbc.queryForObject("SELECT status FROM ipr_email_queue WHERE dedup_key=?",String.class,"receipt:"+id)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT recipient FROM ipr_email_queue WHERE dedup_key=?",String.class,"receipt:"+id)).isEqualTo("one@example.invalid");
        var sender=mock(in.gov.jci.hrms.service.EmailService.class);
        var dispatcher=new IprEmailDispatcher(jdbc,sender);
        tx.executeWithoutResult(s->dispatcher.dispatch());
        verify(sender,times(3)).send(anyString(),anyString(),anyString());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ipr_email_queue WHERE status='SENT'",Integer.class)).isEqualTo(3);
        tx.execute(s->service.submitted(employee,id,1,"DOWNLOAD"));
        assertThat(service.access(employee,id)).hasSize(2);
        assertThatThrownBy(()->jdbc.update("UPDATE ipr_access_log SET actor_name='changed' WHERE return_id=?",id)).hasMessageContaining("append-only");
        assertThatThrownBy(()->jdbc.update("DELETE FROM ipr_revisions WHERE return_id=?",id)).hasMessageContaining("append-only");
        var expired=new IprService(jdbc,json,validator,rbac,Clock.fixed(now.plusSeconds(86401),ZoneOffset.UTC));
        assertThatThrownBy(()->tx.execute(s->expired.save(employee,2025,new SaveRequest(4,nil),"amend"))).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("deadline");
        assertThat(((Map<?,?>)tx.execute(s->service.submitted(employee,id,1,"VIEW")).get("form")).get("nilReturn")).isEqualTo(true);
    }
}
