package in.gov.jci.hrms.dto;
import jakarta.validation.constraints.*;
public record RpScoreRecordRequestDTO(@NotNull Long candidateId, @DecimalMin("0") @DecimalMax("100") double written,
                                      @DecimalMin("0") @DecimalMax("100") double apar,
                                      @DecimalMin("0") @DecimalMax("100") double service,
                                      Double postScore, String moderationReason) { }
