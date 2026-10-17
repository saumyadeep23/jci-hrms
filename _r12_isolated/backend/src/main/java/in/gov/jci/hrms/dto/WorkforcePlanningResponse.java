package in.gov.jci.hrms.dto;

import java.time.LocalDate;
import java.util.List;

/** Read-only business-date workforce position; no operational state is modified. */
public record WorkforcePlanningResponse(LocalDate businessDate, List<Group> groups, List<String> diagnostics) {
    public record Group(Long groupId, String groupCode, int sanctioned, long allocated, long occupied,
                        long vacant, long reserved, long unavailable, long unallocated, long excessSeats,
                        long excessIncumbents) {}
}
