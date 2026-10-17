package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PunchType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

/** HR-entered legacy BAS punch. It is retained as raw punch evidence, rather than pretending to be a mobile capture. */
public record BasManualPunchRequest(
        @NotBlank String paycode,
        @NotNull LocalDateTime punchTime,
        @NotNull PunchType punchType,
        String remarks
) { }
