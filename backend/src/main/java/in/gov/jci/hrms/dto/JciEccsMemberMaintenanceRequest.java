package in.gov.jci.hrms.dto;
import jakarta.validation.constraints.DecimalMin; import jakarta.validation.constraints.NotNull; import java.math.BigDecimal;
public record JciEccsMemberMaintenanceRequest(@NotNull @DecimalMin("0") BigDecimal shareBalance,@NotNull @DecimalMin("0") BigDecimal fundBalance,@NotNull @DecimalMin("0") BigDecimal securityBalance,@NotNull @DecimalMin("0") BigDecimal thriftMonthlyAmount){}
