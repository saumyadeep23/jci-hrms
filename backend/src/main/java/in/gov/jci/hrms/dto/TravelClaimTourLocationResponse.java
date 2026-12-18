package in.gov.jci.hrms.dto;
import in.gov.jci.hrms.entity.TravelClaimTourLocation; import java.time.LocalDateTime;
public record TravelClaimTourLocationResponse(Long id,Integer cityId,String cityName,String stateCode,String tadaCityClass,Integer sequenceNo,LocalDateTime arrivalDateTime) {
 public static TravelClaimTourLocationResponse from(TravelClaimTourLocation l){return new TravelClaimTourLocationResponse(l.getId(),l.getCity()==null?null:l.getCity().getId(),l.getCityName(),l.getStateCode(),l.tadaCityClass(),l.getSequenceNo(),l.getArrivalDateTime());}
}
