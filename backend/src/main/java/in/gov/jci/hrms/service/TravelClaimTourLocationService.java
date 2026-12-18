package in.gov.jci.hrms.service;
import in.gov.jci.hrms.dto.*; import in.gov.jci.hrms.entity.*; import in.gov.jci.hrms.exception.BusinessRuleViolationException; import in.gov.jci.hrms.repository.*; import org.springframework.stereotype.Service; import org.springframework.transaction.annotation.Transactional; import java.time.Instant; import java.util.*;
@Service public class TravelClaimTourLocationService {
 private final StateMasterRepository states; private final TravelClaimRepository claims; private final CityCategoryRepository cities; private final TravelClaimTourLocationRepository locations; private final TravelClaimJourneyLegRepository legs; private final TravelClaimOvernightStayRepository stays;
 public TravelClaimTourLocationService(TravelClaimRepository c,CityCategoryRepository ci,TravelClaimTourLocationRepository l,TravelClaimJourneyLegRepository j,TravelClaimOvernightStayRepository s,StateMasterRepository st){states=st;claims=c;cities=ci;locations=l;legs=j;stays=s;}
 @Transactional(readOnly=true) public List<TravelClaimTourLocationResponse> list(Long id,String code){ownedReadOnly(id,code);return locations.findByClaim_IdAndActiveTrueOrderBySequenceNoAsc(id).stream().map(TravelClaimTourLocationResponse::from).toList();}
 @Transactional(readOnly=true) public List<TravelClaimCityLookupResponse> listCities(){return cities.findAll().stream().map(TravelClaimCityLookupResponse::from).sorted(java.util.Comparator.comparing(TravelClaimCityLookupResponse::cityName)).toList();}
 @Transactional public TravelClaimTourLocationResponse add(Long id,String code,TravelClaimTourLocationRequest r){
  TravelClaim c=owned(id,code); requireEditable(c);
  if(r.arrivalDateTime()==null)throw new BusinessRuleViolationException("Effective arrival timestamp is required");
  TravelClaimTourLocation x=new TravelClaimTourLocation(); x.setClaim(c);
  if(r.cityId()!=null){
   if(r.otherCityName()!=null&&!r.otherCityName().isBlank())throw new BusinessRuleViolationException("Choose a configured city or Other, not both");
   CityCategory city=cities.findById(r.cityId()).orElseThrow(()->new BusinessRuleViolationException("Selected city is not configured"));
   if(r.stateCode()!=null&&!r.stateCode().equals(city.getStateCode()))throw new BusinessRuleViolationException("Selected city does not belong to the selected state");
   if(r.tadaCityClass()!=null&&!r.tadaCityClass().equals(city.tadaCityClass()))throw new BusinessRuleViolationException("Configured city class cannot be overridden");
   x.setCity(city);
  }else{
   String name=r.otherCityName()==null?"":r.otherCityName().trim();
   if(name.isEmpty()||name.length()>100)throw new BusinessRuleViolationException("Other city / town name is required and must not exceed 100 characters");
   if(!"OTHERS".equals(r.tadaCityClass()))throw new BusinessRuleViolationException("Other destinations must use Non-X class");
   StateMaster state=states.findByStateCode(r.stateCode()==null?"":r.stateCode()).filter(StateMaster::isActive).orElseThrow(()->new BusinessRuleViolationException("Select an active state / UT"));
   if(cities.findAll().stream().anyMatch(city->state.getStateCode().equals(city.getStateCode())&&name.equalsIgnoreCase(city.getCityName())))throw new BusinessRuleViolationException("This city is configured; select it from the city dropdown");
   x.setOtherDestination(name,state.getStateCode());
  }
  x.setArrivalDateTime(r.arrivalDateTime());
  x.setSequenceNo(locations.findTopByClaim_IdOrderBySequenceNoDesc(id).map(v->v.getSequenceNo()+1).orElse(1));
  return TravelClaimTourLocationResponse.from(locations.save(x));
 }
 private void requireEditable(TravelClaim claim){if(claim.getStatus()!=TravelClaimStatus.DRAFT&&claim.getStatus()!=TravelClaimStatus.RETURNED_FOR_CORRECTION)throw new BusinessRuleViolationException("Tour locations can only be changed for draft or returned claims");}
 @Transactional public void remove(Long id,Long locationId,String code){requireEditable(owned(id,code)); TravelClaimTourLocation l=locations.findByIdAndClaim_Id(locationId,id).orElseThrow(()->new BusinessRuleViolationException("Tour location not found")); long legCount=legs.findByClaim_IdOrderBySequenceNoAsc(id).stream().filter(x->x.getTourLocation()!=null&&locationId.equals(x.getTourLocation().getId())).count(); long stayCount=stays.findByClaim_IdOrderBySequenceNoAsc(id).stream().filter(x->x.getTourLocation()!=null&&locationId.equals(x.getTourLocation().getId())).count(); if(legCount+stayCount>0)throw new BusinessRuleViolationException("Tour location is linked to "+legCount+" journey leg(s) and "+stayCount+" overnight stay(s)"); l.setActive(false);l.setUpdatedAt(Instant.now());locations.save(l);}
 // Read requests must not acquire SELECT FOR UPDATE locks in a read-only transaction.
 private TravelClaim ownedReadOnly(Long id,String code){TravelClaim c=claims.findById(id).orElseThrow(()->new BusinessRuleViolationException("Travel claim not found"));if(!c.getEmployeeCode().equals(code))throw new BusinessRuleViolationException("Claim does not belong to employee");return c;}
 private TravelClaim owned(Long id,String code){TravelClaim c=claims.findByIdForUpdate(id).orElseThrow(()->new BusinessRuleViolationException("Travel claim not found"));if(!c.getEmployeeCode().equals(code))throw new BusinessRuleViolationException("Claim does not belong to employee");return c;}
}
