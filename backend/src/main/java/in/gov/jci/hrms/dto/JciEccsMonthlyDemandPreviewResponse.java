package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.util.List;

/** Review-only demand calculation. It has no financial effect until the official confirms submission. */
public record JciEccsMonthlyDemandPreviewResponse(int salaryYear, int salaryMonth, String cycleCode,
                                                   boolean alreadySubmitted, BigDecimal totalExpectedAmount,
                                                   List<JciEccsCollectionDetailResponse> details) { }
