package in.gov.jci.hrms.service;
import java.nio.file.Path;
public interface DocumentRedactionService { RedactionResult redact(Path safeTemporaryFile, RedactionPolicy policy); }
