package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.CpfApplicationDocumentSubmission;
import in.gov.jci.hrms.repository.CpfApplicationRepository;
import in.gov.jci.hrms.service.DocumentStorageService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/payroll/trust/withdrawal-applications")
public class CpfApplicationDocumentController {
    private final CpfApplicationRepository applications;
    private final DocumentStorageService storage;
    private final ObjectMapper mapper;

    public CpfApplicationDocumentController(CpfApplicationRepository applications, DocumentStorageService storage, ObjectMapper mapper) {
        this.applications = applications;
        this.storage = storage;
        this.mapper = mapper;
    }

    @GetMapping("/{id}/documents/{index}")
    @PreAuthorize("hasAnyRole('FIN_ADMIN_CPF', 'FIN_MAKER_CPF', 'FIN_ADMIN')")
    public ResponseEntity<byte[]> download(@PathVariable UUID id, @PathVariable int index) throws IOException {
        var application = applications.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        List<CpfApplicationDocumentSubmission> documents = mapper.readValue(application.getSubmittedDocuments(), new TypeReference<>() {});
        if (index < 0 || index >= documents.size()) { throw new ResponseStatusException(HttpStatus.NOT_FOUND); }
        var document = documents.get(index);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(document.originalFilename(), StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(storage.read(document.s3Key()));
    }
}
