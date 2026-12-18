package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.Employee360Response;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.junit.jupiter.api.Test;
import java.sql.ResultSet;
import java.lang.reflect.Proxy;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class Employee360PostingTest {
    @Test void readsPostingFromSubstantivePostEvenWhenLegacyViewPostingIsBlank() {
        var service=new Employee360Service(new JdbcTemplate(){
            @Override public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
                assertTrue(sql.contains("inc.assignment_type = 'SUBSTANTIVE'"));
                assertTrue(sql.contains("inc.start_date <= CURRENT_DATE"));
                assertTrue(sql.contains("inc.end_date >= CURRENT_DATE"));
                assertTrue(sql.contains("ro.id = p.ro_id"));
                assertTrue(sql.contains("dpc.id = p.dpc_id"));
                assertEquals(5L,args[0]);
                Map<String,Object> values=Map.of("employee_id",5L,"assigned_post_id",55L,
                        "assigned_post_code","HO-IT-E3-01","assigned_ro_name","Head Office Kolkata",
                        "assigned_type","SUBSTANTIVE","current_basic_pay",new java.math.BigDecimal("61800"));
                var row=(ResultSet)Proxy.newProxyInstance(ResultSet.class.getClassLoader(),new Class[]{ResultSet.class},(proxy,method,params)->{
                    if(method.getName().equals("getLong"))return values.getOrDefault(params[0],0L);
                    if(method.getName().startsWith("get"))return values.get(params[0]);
                    return null;
                });
                try {return List.of(mapper.mapRow(row,0));}catch(Exception ex){throw new AssertionError(ex);}
            }
        });
        var profile=service.getById(5L);
        assertEquals("Head Office Kolkata",profile.roName());assertEquals(55L,profile.currentPostId());
        assertEquals("SUBSTANTIVE",profile.currentAssignmentType());
        assertEquals(new java.math.BigDecimal("61800"),profile.currentBasicPay());
        assertNull(profile.dpcName());
    }
    @Test void rejectsAmbiguousCurrentPostAssignmentsInsteadOfChoosingAnOffice() {
        var row=new com.fasterxml.jackson.databind.ObjectMapper().convertValue(Map.of("employeeId",5L),Employee360Response.class);
        var service=new Employee360Service(new JdbcTemplate(){
            @SuppressWarnings("unchecked") @Override public <T> List<T> query(String sql,RowMapper<T> mapper,Object...args){return (List<T>)(List<?>)List.of(row,row);}
        });
        assertThrows(BusinessRuleViolationException.class,()->service.getById(5L));
    }
    @SuppressWarnings("removal") public static void main(String[] args)throws Exception {
        System.setSecurityManager(new SecurityManager(){@Override public void checkPermission(java.security.Permission p){if(p instanceof java.net.SocketPermission)throw new SecurityException("Network disabled");}});
        int count=0;for(var method:Employee360PostingTest.class.getDeclaredMethods())if(method.isAnnotationPresent(Test.class)){
            try{method.invoke(new Employee360PostingTest());count++;}catch(java.lang.reflect.InvocationTargetException ex){throw new AssertionError(method.getName(),ex.getCause());}
        }
        System.out.println("PASS: "+count+" post-linked PIMS regressions; network disabled.");
    }
}
