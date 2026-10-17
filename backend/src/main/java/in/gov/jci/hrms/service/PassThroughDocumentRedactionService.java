package in.gov.jci.hrms.service;
import java.nio.file.Path;import org.springframework.stereotype.Service;
/** No masking policy is active until configured; this adapter never claims redaction occurred. */
@Service public class PassThroughDocumentRedactionService implements DocumentRedactionService { public RedactionResult redact(Path file,RedactionPolicy policy){return new RedactionResult(policy.required()?RedactionOutcome.REVIEW_REQUIRED:RedactionOutcome.NOT_REQUIRED,file,policy.version());} }
