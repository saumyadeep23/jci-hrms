package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.RetentionBasis;
import in.gov.jci.hrms.entity.RetentionMode;
import in.gov.jci.hrms.entity.RetentionUnit;
import org.springframework.stereotype.Service;
import java.time.LocalDate;

/** Authoritative, non-destructive retention calculation. A missing basis date is a configuration/data exception, never guessed. */
@Service
public class RetentionCalculator {
    public RetentionCalculation calculate(RetentionMode mode, RetentionBasis basis, Integer period, RetentionUnit unit,
                                          LocalDate uploadDate, LocalDate documentDate, LocalDate effectiveDate,
                                          LocalDate separationDate, LocalDate expiryDate, LocalDate supersededDate,
                                          boolean legalHold, LocalDate today) {
        if (legalHold) return new RetentionCalculation(null, null, "LEGAL_HOLD");
        if (mode == RetentionMode.PERMANENT) return new RetentionCalculation(null, null, "PERMANENT");
        LocalDate start = switch (basis) {
            case UPLOAD_DATE -> uploadDate; case DOCUMENT_DATE -> documentDate; case EFFECTIVE_DATE -> effectiveDate;
            case EMPLOYEE_SEPARATION_DATE -> separationDate; case DOCUMENT_EXPIRY_DATE -> expiryDate; case SUPERSEDED_DATE -> supersededDate;
        };
        if (start == null || period == null || unit == null) return new RetentionCalculation(start, null, "CONFIGURATION_EXCEPTION");
        LocalDate until = switch (unit) { case DAYS -> start.plusDays(period); case MONTHS -> start.plusMonths(period); case YEARS -> start.plusYears(period); };
        return new RetentionCalculation(start, until, until.isBefore(today) ? "RETENTION_EXPIRED" : "ACTIVE");
    }
}
