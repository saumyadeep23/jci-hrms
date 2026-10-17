package in.gov.jci.hrms.service;
import java.nio.file.Path;
public record RedactionResult(RedactionOutcome outcome, Path output, String policyVersion) { }
