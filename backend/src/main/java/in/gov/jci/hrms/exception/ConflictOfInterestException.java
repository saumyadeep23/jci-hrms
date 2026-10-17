package in.gov.jci.hrms.exception;
/** Raised when an ESB maker attempts to approve their own legacy record. */
public class ConflictOfInterestException extends RuntimeException { public ConflictOfInterestException(String message) { super(message); } }
