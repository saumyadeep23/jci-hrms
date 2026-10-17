package in.gov.jci.hrms.dto;

/** Deliberately excludes reset URL, token, credentials and email infrastructure details. */
public record AdminPasswordResetResponse(String status, String message) { }
