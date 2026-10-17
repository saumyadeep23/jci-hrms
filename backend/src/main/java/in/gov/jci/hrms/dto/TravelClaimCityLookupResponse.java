package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.CityCategory;

/** Read-only canonical city master lookup for the Tour Locations picker - never the rate master, never free text. */
public record TravelClaimCityLookupResponse(Integer cityId, String cityName, String stateCode, String tadaCityClass) {
    public static TravelClaimCityLookupResponse from(CityCategory city) {
        return new TravelClaimCityLookupResponse(city.getId(), city.getCityName(), city.getStateCode(), city.tadaCityClass());
    }
}
