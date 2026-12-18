package in.gov.jci.hrms.ipr;

import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static in.gov.jci.hrms.ipr.IprModels.*;

@RestController
@RequestMapping("/api/ipr")
@PreAuthorize("isAuthenticated()")
public class IprController {
    private final IprService service; private final IprPdfService pdf;
    public IprController(IprService service,IprPdfService pdf) {this.service=service;this.pdf=pdf;}
    @GetMapping("/cycles") public Object cycles(Authentication a) {return service.cycles(a);}
    @GetMapping("/profile") public Object profile(Authentication a) {return service.profile(a);}
    @GetMapping("/mine") public Object mine(Authentication a) {return service.history(a);}
    @GetMapping("/mine/{year}") public Object draft(Authentication a,@PathVariable int year) {return service.draft(a,year);}
    @PostMapping("/mine/{year}/{action}") public Object save(Authentication a,@PathVariable int year,@PathVariable String action,@Valid @RequestBody SaveRequest request) {return service.save(a,year,request,action);}
    @GetMapping("/returns/{id}/revisions") public Object revisions(Authentication a,@PathVariable long id) {return service.revisions(a,id);}
    @GetMapping("/returns/{id}/access") public Object access(Authentication a,@PathVariable long id) {return service.access(a,id);}
    @GetMapping("/returns/{id}") public Object submitted(Authentication a,@PathVariable long id,@RequestParam(required=false) Integer revision) {return service.submitted(a,id,revision,"VIEW");}
    @GetMapping("/returns/{id}/pdf") public ResponseEntity<byte[]> download(Authentication a,@PathVariable long id,@RequestParam(required=false) Integer revision) {
        var data=service.submitted(a,id,revision,"DOWNLOAD");
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
            .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"IPR-"+data.get("reportingYear")+"-"+id+"-v"+data.get("revision")+".pdf\"")
            .body(pdf.generate(data));
    }
    @GetMapping("/collection") public Object collections(Authentication a) {return service.adminCycles(a);}
    @PostMapping("/collection") public void create(Authentication a,@Valid @RequestBody CycleRequest c) {service.createCycle(a,c);}
    @PostMapping("/collection/{year}/notify") public void notify(Authentication a,@PathVariable int year) {service.notifyCycle(a,year);}
    @GetMapping("/collection/{year}/compliance") public Object compliance(Authentication a,@PathVariable int year) {return service.compliance(a,year);}
    @GetMapping("/collection/mail-status") public Object mail(Authentication a) {return service.mailStatus(a);}
    @PostMapping("/collection/retry-mail") public void retry(Authentication a) {service.retryMail(a);}
    @GetMapping("/analytics") public Object analytics(Authentication a) {return service.analyticsDirectory(a);}
    @GetMapping("/analytics/compliance-trends") public Object trends(Authentication a) {return service.complianceTrends(a);}
}
