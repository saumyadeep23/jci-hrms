package in.gov.jci.hrms.dto;
import java.time.LocalDateTime;
public record TravelClaimTourLocationRequest(Integer cityId, LocalDateTime arrivalDateTime) {}
