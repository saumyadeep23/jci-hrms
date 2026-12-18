package in.gov.jci.hrms.dto;
import java.time.Instant;
import java.util.List;
public record TourView(Long id, String reference, Long employeeId, String employeeCode, String employeeName,
    String designation, String status, boolean postFacto, TourForm form, List<RouteStep> route,
    int routePosition, Long currentAssigneeId, List<Action> history, List<Document> documents,
    Instant submittedAt, Instant approvedAt, long version, Long travelClaimId) {
    public record RouteStep(Long employeeId, String name, String designation, String type) {}
    public record Action(String action, Long actorId, String actorName, String remarks, Instant at) {}
    public record Document(String id, String name, String key, String mimeType, long bytes) {}
}
