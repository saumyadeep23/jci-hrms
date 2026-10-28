package in.gov.jci.hrms.entity;

/**
 * ALLOCATED -&gt; AUTHORIZED -&gt; SUBMITTED -&gt; (PAID | FAILED); FAILED -&gt; SUBMITTED (resubmit, same
 * revision) or -&gt; ALLOCATED (material change, new revision + re-authorization); any state -&gt;
 * UNDER_INVESTIGATION (duplicate-payment exception) with exactly one exit, an operator resolution
 * back to PAID or FAILED. PAID and CANCELLED are terminal - no code path ever leaves them.
 */
public enum RemittanceItemStatus {
    ALLOCATED,
    AUTHORIZED,
    SUBMITTED,
    PAID,
    FAILED,
    UNDER_INVESTIGATION,
    CANCELLED
}
