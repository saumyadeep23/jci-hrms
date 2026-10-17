package in.gov.jci.hrms.service;
import in.gov.jci.hrms.entity.DocumentType;import org.springframework.stereotype.Service;
@Service public class DefaultRedactionPolicyResolver implements RedactionPolicyResolver { public RedactionPolicy resolve(DocumentType type){return RedactionPolicy.none();} }
