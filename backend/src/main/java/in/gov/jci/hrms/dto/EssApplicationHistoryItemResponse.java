package in.gov.jci.hrms.dto;

import java.time.Instant;
import java.time.LocalDate;

/** Employee-visible, self-scoped application register.  Deliberately exposes a display number, never a workflow key. */
public record EssApplicationHistoryItemResponse(
        String applicationNumber, String applicationType, LocalDate startDate, LocalDate endDate,
        Instant submittedAt, String status, String pendingWithName, String pendingWithDesignation,
        boolean nonDebit, boolean cancellable, Instant departureAt, Instant returnAt) { }
