package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.EsbServiceBookReadModelDto;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.EsbViewService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.Set;
import java.util.stream.Collectors;

@RestController @RequestMapping("/api/v1/esb")
public class EsbViewController {
 private final EsbViewService views; public EsbViewController(EsbViewService views){this.views=views;}
 @GetMapping("/my-service-book") @PreAuthorize("isAuthenticated()") public EsbServiceBookReadModelDto mine(Authentication authentication){Long id=SecurityUtils.currentEmployeeId(authentication);if(id==null)throw new BusinessRuleViolationException("Your token has no employee_id claim");return views.getEmployeeServiceBook(id,String.valueOf(id),roles(authentication));}
 @GetMapping("/employee/{employeeCode}") @PreAuthorize("isAuthenticated()") public EsbServiceBookReadModelDto employee(@PathVariable String employeeCode,Authentication authentication){return views.getEmployeeServiceBookByCode(employeeCode,user(authentication),roles(authentication));}
 @GetMapping("/employee/{employeeCode}/part/{partNumber}") @PreAuthorize("isAuthenticated()") public Object part(@PathVariable String employeeCode,@PathVariable String partNumber,Authentication authentication){var book=views.getEmployeeServiceBookByCode(employeeCode,user(authentication),roles(authentication)); return switch(partNumber.toUpperCase()){case "I"->book.partI();case "II"->book.partII();case "III"->book.partIII();case "IV"->book.partIV();case "V"->book.partV();case "VI"->book.partVI();default->throw new IllegalArgumentException("partNumber must be I through VI");};}
 private String user(Authentication a){Long id=SecurityUtils.currentEmployeeId(a);return id==null?SecurityUtils.currentUsername(a):String.valueOf(id);} private Set<String> roles(Authentication a){return a.getAuthorities().stream().map(x->x.getAuthority().replaceFirst("^ROLE_","")).collect(Collectors.toSet());}
}
