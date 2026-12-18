package in.gov.jci.hrms.dto;
import java.time.LocalDateTime;
public record TravelClaimTourLocationRequest(Integer cityId, LocalDateTime arrivalDateTime,
        String stateCode, String otherCityName, String tadaCityClass) {
    public TravelClaimTourLocationRequest(Integer cityId, LocalDateTime arrivalDateTime) {
        this(cityId, arrivalDateTime, null, null, null);
    }
}
