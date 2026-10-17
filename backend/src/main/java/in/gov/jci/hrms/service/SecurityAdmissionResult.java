package in.gov.jci.hrms.service;
public record SecurityAdmissionResult(SecurityAdmissionOutcome outcome, byte[] admittedContent, String mimeType,
 String safeFilename, String reasonCode, String redactionPolicyVersion, String scanProvider, String scanEngineVersion) {
 public SecurityAdmissionResult(SecurityAdmissionOutcome outcome, byte[] admittedContent, String mimeType,
  String safeFilename, String reasonCode, String redactionPolicyVersion) {
  this(outcome, admittedContent, mimeType, safeFilename, reasonCode, redactionPolicyVersion, null, null);
 }
 public boolean admitted(){return outcome==SecurityAdmissionOutcome.ADMITTED;}
}
