package in.gov.jci.hrms.dto;

/**
 * HR workbench action request (return reason, recommendation/sanction remarks).
 * reason is required for RETURN; optional for other actions.
 */
public record LtcWorkflowActionRequest(
        String reason,
        Long expectedVersion
) {}
