package in.gov.jci.hrms.dto;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
/** Approved source event envelope; documentUris refer to existing ePF file_s3_key values, never copied binaries. */
public record EsbAutoIngestionRequest(Long employeeId, String eventType, String sourceTransactionId, String sourceStatus,
                                      LocalDate effectiveDate, LocalDate orderDate, String orderReference,
                                      Map<String,Object> sourcePayload, List<String> documentUris) { }
