package in.gov.jci.hrms.dto; import java.time.LocalDate; import java.util.List;
public record WorkforceForecastResponse(LocalDate from,LocalDate to,List<Entry> projections,List<String> diagnostics){public record Entry(Long employeeId,Long postId,LocalDate expectedDate,String source,String status,String evidence){}}
