package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.service.RemittancePayeeService;
import in.gov.jci.hrms.security.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/remittance/payees")
public class RemittancePayeeController {
    private static final String VIEW="@claimAuthorization.supplementaryBill(authentication,#id,'REMITTANCE_VIEW') or @claimAuthorization.supplementaryBill(authentication,#id,'REMITTANCE_PREPARE') or @claimAuthorization.supplementaryBill(authentication,#id,'REMITTANCE_PAYEE_ENTITLEMENT_VERIFY')";
    private static final String EDIT="@claimAuthorization.supplementaryBill(authentication,#id,'REMITTANCE_PREPARE')";
    private final RemittancePayeeService service;private final ClaimAuthorization authorization;
    public RemittancePayeeController(RemittancePayeeService service,ClaimAuthorization authorization){this.service=service;this.authorization=authorization;}
    @GetMapping
    @PreAuthorize("@rbac.hasPermission(authentication,'REMITTANCE_VIEW') or @rbac.hasPermission(authentication,'REMITTANCE_PAYEE_ENTITLEMENT_VERIFY')")
    public List<RemittancePayeeService.Summary> list(Authentication auth){return service.list(authorization.supplementaryScope(auth,"REMITTANCE_VIEW","REMITTANCE_PREPARE","REMITTANCE_PAYEE_ENTITLEMENT_VERIFY"));}
    @GetMapping("/{id}") @PreAuthorize(VIEW)
    public RemittancePayeeService.Detail detail(@PathVariable Long id){return service.detail(id);}
    public record Recipients(List<RemittancePayeeService.Recipient> recipients,String reviewToken){}
    public record Declaration(boolean checked,String remarks,String reviewToken){}
    public record BankRequest(String accountHolder,String accountNo,String ifsc,String bankName,String branch,String reviewToken){}
    @PostMapping("/{id}/reset-recipients") @PreAuthorize(EDIT)
    public void reset(@PathVariable Long id,@RequestBody Declaration body,Authentication auth){service.resetRecipients(id,body.remarks(),SecurityUtils.currentEmployeeId(auth),body.reviewToken());}
    @PostMapping("/{id}/recipients") @PreAuthorize(EDIT)
    public void recipients(@PathVariable Long id,@RequestBody Recipients body,Authentication auth){service.split(id,body.recipients(),SecurityUtils.currentEmployeeId(auth),body.reviewToken());}
    @PostMapping("/{id}/bank") @PreAuthorize(EDIT)
    public void bank(@PathVariable Long id,@RequestBody BankRequest body,Authentication auth){service.bank(id,new RemittancePayeeService.Bank(body.accountHolder(),body.accountNo(),body.ifsc(),body.bankName(),body.branch()),SecurityUtils.currentEmployeeId(auth),body.reviewToken());}
    @PostMapping("/{id}/documents") @PreAuthorize(EDIT)
    public void upload(@PathVariable Long id,@RequestParam String category,@RequestParam MultipartFile file,@RequestParam String reviewToken,Authentication auth){service.upload(id,category,file,SecurityUtils.currentEmployeeId(auth),reviewToken);}
    @PostMapping("/{id}/entitlement")
    @PreAuthorize("@claimAuthorization.supplementaryBill(authentication,#id,'REMITTANCE_PAYEE_ENTITLEMENT_VERIFY')")
    public void entitlement(@PathVariable Long id,@RequestBody Declaration body,Authentication auth){
        if(!body.checked())throw new in.gov.jci.hrms.exception.BusinessRuleViolationException("Confirm recipient entitlement and approved share");
        service.entitlement(id,SecurityUtils.currentEmployeeId(auth),body.remarks(),body.reviewToken());
    }
    @PostMapping("/{id}/verify") @PreAuthorize(EDIT)
    public void verify(@PathVariable Long id,@RequestBody Declaration body,Authentication auth){service.verify(id,SecurityUtils.currentEmployeeId(auth),body.checked(),body.reviewToken());}
    @GetMapping("/{id}/documents/{documentId}") @PreAuthorize(VIEW)
    public ResponseEntity<byte[]> document(@PathVariable Long id,@PathVariable Long documentId){var file=service.content(id,documentId);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(file.mime())).header(HttpHeaders.CONTENT_DISPOSITION,"inline")
            .header("X-Content-Type-Options","nosniff").cacheControl(CacheControl.noStore()).body(file.bytes());}
}
