package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.VacancyStatus;

import java.util.List;

import static in.gov.jci.hrms.entity.VacancyStatus.ABOLISHED;
import static in.gov.jci.hrms.entity.VacancyStatus.APPROVED_PENDING;
import static in.gov.jci.hrms.entity.VacancyStatus.FROZEN;
import static in.gov.jci.hrms.entity.VacancyStatus.OCCUPIED;
import static in.gov.jci.hrms.entity.VacancyStatus.RESERVED_FOR_PROMOTION;
import static in.gov.jci.hrms.entity.VacancyStatus.VACANT;

/**
 * Why a Post Management screen is asking for a post: the purpose fixes BOTH the permission the caller
 * must hold and the seat statuses that are eligible, so the browser can never widen either by itself.
 * The workflow services keep their own server-side validation as the final control.
 */
public enum PostLookupPurpose {

    /** Joining / Transfer / Promotion destination: an eligible vacant seat only. */
    MOVEMENT_DESTINATION_SUBSTANTIVE("POST_MOVEMENT_SUBMIT", List.of(VACANT)),
    /** Acting / Additional Charge / Look After: vacant or occupied, never frozen, abolished or pending. */
    MOVEMENT_DESTINATION_NON_SUBSTANTIVE("POST_MOVEMENT_SUBMIT", List.of(VACANT, OCCUPIED)),
    /** Transfer / Release / Promotion source: an existing, non-abolished seat. */
    MOVEMENT_SOURCE("POST_MOVEMENT_SUBMIT", List.of(VACANT, OCCUPIED, FROZEN, APPROVED_PENDING)),
    /** Reconciliation hold: any non-abolished seat. */
    RECON_HOLD("POST_REQUEST_SUBMIT", List.of(VACANT, OCCUPIED, FROZEN, APPROVED_PENDING)),
    /** Roster mapping: non-abolished, non-frozen seat. */
    ROSTER_MAPPING("POST_ROSTER_SUBMIT", List.of(VACANT, OCCUPIED, APPROVED_PENDING)),
    /** Authority configuration (POST-08): an occupied seat only, so the authority has an incumbent. */
    AUTHORITY_CONFIGURATION("POST_AUTHORITY_SUBMIT", List.of(OCCUPIED)),
    /** Read-only authority register/history filter: every seat, including abolished ones. */
    AUTHORITY_HISTORY("POST_AUTHORITY_VIEW", List.of(VACANT, OCCUPIED, FROZEN, ABOLISHED, APPROVED_PENDING, RESERVED_FOR_PROMOTION)),
    /** Identity change: an existing selected seat. */
    IDENTITY_CHANGE("POST_REQUEST_SUBMIT", List.of(VACANT, OCCUPIED, FROZEN, APPROVED_PENDING)),
    /** Read-only roster history: every seat, including abolished ones. */
    HISTORY_ROSTER("POST_ROSTER_VIEW", List.of(VACANT, OCCUPIED, FROZEN, ABOLISHED, APPROVED_PENDING, RESERVED_FOR_PROMOTION)),
    /** Read-only posting history: every seat, including abolished ones. */
    HISTORY_POSTING("POST_MOVEMENT_VIEW", List.of(VACANT, OCCUPIED, FROZEN, ABOLISHED, APPROVED_PENDING, RESERVED_FOR_PROMOTION)),
    /** Hierarchy link selector (operational/administrative reporting, accepting authority): non-abolished seats. */
    HIERARCHY_LINK("POST_REQUEST_SUBMIT", List.of(VACANT, OCCUPIED, FROZEN, APPROVED_PENDING));

    private final String requiredPermission;
    private final List<VacancyStatus> eligibleStatuses;

    PostLookupPurpose(String requiredPermission, List<VacancyStatus> eligibleStatuses) {
        this.requiredPermission = requiredPermission;
        this.eligibleStatuses = eligibleStatuses;
    }

    public String requiredPermission() {
        return requiredPermission;
    }

    public List<VacancyStatus> eligibleStatuses() {
        return eligibleStatuses;
    }
}
