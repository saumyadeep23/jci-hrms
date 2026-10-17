package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.JciEccsMigrationStatusResponse;
import in.gov.jci.hrms.dto.JciEccsLegacyLoanImportResponse;
import in.gov.jci.hrms.dto.JciEccsStagingMemberRequest;
import in.gov.jci.hrms.service.JciEccsHistoricalMigrationService;
import in.gov.jci.hrms.service.JciEccsLegacyLoanImportService;
import in.gov.jci.hrms.security.SecurityUtils;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/** Historical Migration Service (spec section 4.6) - not part of the spec's own REST endpoint list
 * (section 5), but needs an entry point the same way legacy-migration's stage/validate-and-promote does. */
@RestController
@RequestMapping("/api/jcieccs/migration")
@PreAuthorize("hasAnyRole('COOP_ADMIN', 'SUPER_ADMIN') or @rbac.hasPermission(authentication, 'JCIECCS_APPROVE')")
public class JciEccsMigrationController {

    private final JciEccsHistoricalMigrationService migrationService;
    private final JciEccsLegacyLoanImportService legacyLoanImportService;

    public JciEccsMigrationController(JciEccsHistoricalMigrationService migrationService,
                                       JciEccsLegacyLoanImportService legacyLoanImportService) {
        this.migrationService = migrationService;
        this.legacyLoanImportService = legacyLoanImportService;
    }

    @PostMapping("/stage/members")
    public ResponseEntity<Void> stageMembers(@Valid @RequestBody List<JciEccsStagingMemberRequest> requests) {
        migrationService.stage(requests);
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @PostMapping("/validate-and-promote")
    public JciEccsMigrationStatusResponse validateAndPromote() {
        migrationService.validateAndPromote();
        return migrationService.getStatus();
    }

    /** A controlled, administrator-only import for the agreed legacy register. The service validates the
     * complete workbook before committing its loan, schedule, and repayment ledger rows. */
    @PostMapping(value = "/import/loans", consumes = "multipart/form-data")
    public ResponseEntity<JciEccsLegacyLoanImportResponse> importLoans(@RequestParam("file") MultipartFile file,
                                                                         Authentication authentication) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(legacyLoanImportService.importWorkbook(file, SecurityUtils.currentEmployeeId(authentication)));
    }

    @GetMapping("/status")
    @PreAuthorize("hasAnyRole('COOP_ADMIN', 'SUPER_ADMIN') or @rbac.hasPermission(authentication, 'JCIECCS_VIEW')")
    public JciEccsMigrationStatusResponse status() {
        return migrationService.getStatus();
    }
}
