package in.gov.jci.hrms.dto;
import jakarta.validation.constraints.*; import java.util.*;
public record RpPanelApprovalRequestDTO(@NotEmpty List<Entry> entries) { public record Entry(@NotNull Long employeeId,@Min(1) int meritRank,boolean reserve){} }
