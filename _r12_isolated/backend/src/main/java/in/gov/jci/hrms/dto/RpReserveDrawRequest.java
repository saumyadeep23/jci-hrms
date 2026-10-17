package in.gov.jci.hrms.dto;
import jakarta.validation.constraints.*; import java.time.LocalDate;
/** Evidence is intentionally mandatory; a reserve draw is an order-creation command, never a posting command. */
public record RpReserveDrawRequest(@NotNull Long reservePanelEntryId,@NotNull Long targetPostId,@NotNull LocalDate effectiveDate,@NotBlank String orderNumber,@NotBlank String idempotencyKey,@NotBlank String triggerCode,@NotBlank String competentAuthorityReference) {}
