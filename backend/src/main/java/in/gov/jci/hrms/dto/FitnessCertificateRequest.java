package in.gov.jci.hrms.dto;
import jakarta.validation.constraints.NotNull; import java.time.LocalDate;
public record FitnessCertificateRequest(@NotNull Long documentId,@NotNull LocalDate actualResumptionDate){}
