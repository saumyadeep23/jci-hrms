package in.gov.jci.hrms.ipr;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.RbacSecurity;
import jakarta.validation.Validation;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import static in.gov.jci.hrms.ipr.IprModels.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class IprServiceTest {
    JdbcTemplate jdbc=mock(JdbcTemplate.class);
    RbacSecurity rbac=mock(RbacSecurity.class);
    Instant now=Instant.parse("2026-01-30T12:00:00Z");
    IprService service=new IprService(jdbc,new ObjectMapper().findAndRegisterModules(),Validation.buildDefaultValidatorFactory().getValidator(),rbac,Clock.fixed(now,ZoneOffset.UTC));
    JwtAuthenticationToken employee=new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg","none").subject("employee").claim("employee_id",1).build());
    Map<String,Object> snapshot() {return Map.of("name","Employee", "dependents",List.of(Map.of("id",5,"name","Child")),"spouseName","Spouse");}
    Property property(String owner,LocalDate acquired) {
        return new Property(UUID.randomUUID().toString(),"HOUSE","House A","Address","Kolkata","West Bengal",owner,new BigDecimal("50"),acquired,"PURCHASE","Seller",new BigDecimal("500000"),"",BigDecimal.ZERO,"Savings","Permission 123","");
    }
    @Test void nilReturnNeedsAnExplicitDeclaration() {
        assertThatCode(()->service.validate(new Form(true,List.of(),true),2025,snapshot())).doesNotThrowAnyException();
        assertThatThrownBy(()->service.validate(new Form(true,List.of(),false),2025,snapshot())).hasMessageContaining("declaration");
    }
    @Test void nilAndPropertiesCannotCoexist() {
        assertThatThrownBy(()->service.validate(new Form(true,List.of(property("SELF",LocalDate.of(2020,1,1))),true),2025,snapshot())).hasMessageContaining("Nil");
        assertThatThrownBy(()->service.validate(new Form(false,List.of(),true),2025,snapshot())).hasMessageContaining("Nil");
    }
    @Test void ownershipIsRestrictedToHrRecords() {
        for(String owner:List.of("SELF","SPOUSE","DEPENDENT:5"))
            assertThatCode(()->service.validate(new Form(false,List.of(property(owner,LocalDate.of(2020,1,1))),true),2025,snapshot())).doesNotThrowAnyException();
        assertThatThrownBy(()->service.validate(new Form(false,List.of(property("DEPENDENT:999",LocalDate.of(2020,1,1))),true),2025,snapshot())).hasMessageContaining("HR records");
    }
    @Test void acquisitionMustBeWithinReportingYearEvenWhenSubmittedNextYear() {
        assertThatCode(()->service.validate(new Form(false,List.of(property("SELF",LocalDate.of(2025,12,31))),true),2025,snapshot())).doesNotThrowAnyException();
        assertThatThrownBy(()->service.validate(new Form(false,List.of(property("SELF",LocalDate.of(2026,1,1))),true),2025,snapshot())).hasMessageContaining("reporting year");
    }
    @Test void deadlineBoundaryIsEnforced() {
        assertThatCode(()->service.open(Map.of("deadline",Timestamp.from(now)))).doesNotThrowAnyException();
        assertThatThrownBy(()->service.open(Map.of("deadline",Timestamp.from(now.minusSeconds(1))))).hasMessageContaining("deadline");
    }
    @Test void analyticsAndCollectionFailClosedWithoutGlobalPermissions() {
        assertThatThrownBy(()->service.analyticsDirectory(employee)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->service.adminCycles(employee)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(jdbc);
    }
    @Test void foreignAccessLogsCannotBeReadByGuessingReturnId() {
        when(jdbc.queryForList("SELECT * FROM ipr_returns WHERE id=? AND employee_id=?",50L,1L)).thenReturn(List.of());
        assertThatThrownBy(()->service.access(employee,50)).isInstanceOf(AccessDeniedException.class);
    }
    @Test void duplicatesAndMissingValuationsAreRejected() {
        Property p=property("SELF",LocalDate.of(2020,1,1));
        assertThatThrownBy(()->service.validate(new Form(false,List.of(p,p),true),2025,snapshot())).hasMessageContaining("Duplicate");
        Property unknown=new Property(p.id(),p.type(),p.description(),p.address(),p.district(),p.state(),p.ownerKey(),p.ownershipShare(),p.acquiredOn(),p.acquisitionMode(),p.acquiredFrom(),null,"",p.annualIncome(),p.sourceOfFunds(),"","");
        assertThatThrownBy(()->service.validate(new Form(false,List.of(unknown),true),2025,snapshot())).hasMessageContaining("present value");
    }
    @Test void movableAssetsAndLiabilitiesRequireExplicitNilOrEntries() {
        assertThatThrownBy(()->service.validate(new Form(true,List.of(),true,false,List.of(),true,List.of()),2025,snapshot())).hasMessageContaining("movable assets");
        assertThatThrownBy(()->service.validate(new Form(true,List.of(),true,true,List.of(),false,List.of()),2025,snapshot())).hasMessageContaining("liabilities");
        var debt=new Liability(UUID.randomUUID().toString(),"DEPENDENT:999",new BigDecimal("200000"),"Bank, Kolkata",LocalDate.of(2020,1,1),"Loan","");
        assertThatThrownBy(()->service.validate(new Form(true,List.of(),true,true,List.of(),false,List.of(debt)),2025,snapshot())).hasMessageContaining("Debtor");
    }
}
