package in.gov.jci.hrms.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * VAPT remediation (RVAPT-H2/SEC-027: "auditable access to unmasked values"). Deliberately a
 * structured application log line, not a new row in the existing {@code audit_logs} table/
 * {@code AuditAction} enum - that table's schema (and its {@code ck_audit_logs_action} CHECK
 * constraint) models before/after state on a CREATE/UPDATE/DELETE of an entity, which a read-only
 * "viewed this field unmasked" event does not fit without a migration widening that constraint
 * for a semantics it was not designed for. This is an explicit design decision, not an oversight -
 * see VAPT_REMEDIATION_SUMMARY.md. The log line is structured enough to alert/query on in
 * CloudWatch Logs (this app's existing log destination per infra/main.tf) without that schema
 * change. Only logged when a non-owner actually sees the unmasked value - an employee viewing
 * their own PAN/bank details is not an access worth auditing.
 */
@Component
public class PiiAccessAuditLogger {

    private static final Logger log = LoggerFactory.getLogger("PII_UNMASKED_ACCESS");

    public void logUnmaskedAccess(String fieldName, String entityName, Long targetEmployeeId, String actingUsername) {
        log.info("PII_UNMASKED_ACCESS field={} entity={} targetEmployeeId={} actingUser={}",
                fieldName, entityName, targetEmployeeId, actingUsername);
    }
}
