package in.gov.jci.hrms.dto;

import java.util.List;

public record EssApplicationHistoryResponse(List<EssApplicationHistoryItemResponse> items, long total) { }
