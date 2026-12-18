package in.gov.jci.hrms.controller;
import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.TourWorkflowService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.List;

@RestController
@RequestMapping("/api/tours")
@PreAuthorize("isAuthenticated()")
public class TourWorkflowController {
    private final TourWorkflowService service;
    public TourWorkflowController(TourWorkflowService service) {this.service=service;}
    public record Revision(@Min(0) long version) {}
    public record Decision(@NotBlank String action, @Size(max=2000) String remarks, @Min(0) long version) {}
    public record Update(@NotNull @Valid TourForm form, @Min(0) long version) {}
    @ExceptionHandler(in.gov.jci.hrms.exception.InvalidFilePayloadException.class)
    public ResponseEntity<InvalidFilePayloadResponse> invalidUpload(in.gov.jci.hrms.exception.InvalidFilePayloadException ex) {
        return ResponseEntity.status(ex.getStatus()).body(new InvalidFilePayloadResponse(java.time.Instant.now(),
            ex.getStatus().value(),ex.getErrorCode(),ex.getMessage(),ex.getField(),ex.getAllowedMimeTypes(),ex.getMaxAllowedSizeBytes()));
    }
    @GetMapping("/mine") public List<TourView> mine(Authentication a) {return service.mine(SecurityUtils.currentEmployeeId(a));}
    @GetMapping("/participated") public List<TourView> participated(Authentication a) {return service.participated(SecurityUtils.currentEmployeeId(a));}
    @GetMapping("/inbox") public List<TourView> inbox(Authentication a) {return service.inbox(SecurityUtils.currentEmployeeId(a));}
    @GetMapping("/route-preview") public List<TourView.RouteStep> route(Authentication a) {return service.preview(SecurityUtils.currentEmployeeId(a));}
    @GetMapping("/{id}") public TourView get(@PathVariable Long id,Authentication a) {return service.get(id,SecurityUtils.currentEmployeeId(a));}
    @PostMapping public TourView create(@Valid @RequestBody TourForm f,Authentication a) {return service.create(f,SecurityUtils.currentEmployeeId(a));}
    @PutMapping("/{id}") public TourView update(@PathVariable Long id,@Valid @RequestBody Update req,Authentication a) {return service.update(id,req.form(),req.version(),SecurityUtils.currentEmployeeId(a));}
    @PostMapping("/{id}/submit") public TourView submit(@PathVariable Long id,@Valid @RequestBody Revision req,Authentication a) {return service.submit(id,req.version(),SecurityUtils.currentEmployeeId(a));}
    @PostMapping("/{id}/decision") public TourView decide(@PathVariable Long id,@Valid @RequestBody Decision req,Authentication a) {return service.decide(id,req.action(),req.remarks(),req.version(),SecurityUtils.currentEmployeeId(a));}
    @PostMapping("/{id}/withdraw") public TourView withdraw(@PathVariable Long id,@Valid @RequestBody Decision req,Authentication a) {return service.withdraw(id,req.remarks(),req.version(),SecurityUtils.currentEmployeeId(a));}
    @PostMapping(value="/{id}/documents",consumes="multipart/form-data") public TourView upload(@PathVariable Long id,@RequestParam("file") MultipartFile file,Authentication a) {return service.upload(id,file,SecurityUtils.currentEmployeeId(a));}
    @DeleteMapping("/{id}/documents/{doc}") public TourView remove(@PathVariable Long id,@PathVariable String doc,Authentication a) {return service.removeDocument(id,doc,SecurityUtils.currentEmployeeId(a));}
    @GetMapping("/{id}/documents/{doc}") public ResponseEntity<byte[]> download(@PathVariable Long id,@PathVariable String doc,Authentication a) {
        var actor=SecurityUtils.currentEmployeeId(a);var d=service.document(id,doc,actor);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(d.mimeType()))
            .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(d.name(),java.nio.charset.StandardCharsets.UTF_8).build().toString())
            .header("X-Content-Type-Options","nosniff").body(service.download(id,doc,actor));
    }
    @PreAuthorize("@rbac.hasPermission(authentication, 'TRAVEL_CLAIM_SUBMIT')")
    @PostMapping("/{id}/travel-claim") public java.util.Map<String,Long> claim(@PathVariable Long id,Authentication a) {return java.util.Map.of("claimId",service.createClaim(id,SecurityUtils.currentEmployeeId(a)));}
}
