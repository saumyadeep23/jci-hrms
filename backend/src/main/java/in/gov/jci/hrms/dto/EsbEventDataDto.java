package in.gov.jci.hrms.dto;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
/** Corrected immutable event content; evidence paths must point at existing ePF documents. */
public record EsbEventDataDto(String eventType, LocalDate effectiveDate, Integer eventRank, LocalDate orderDate,
                              String orderReference, Map<String,Object> eventSnapshot, List<String> evidencePaths) { }
