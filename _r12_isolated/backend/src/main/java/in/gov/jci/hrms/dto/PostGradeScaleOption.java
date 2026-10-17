package in.gov.jci.hrms.dto;

/** Grade scale choice for a post request: the scale code is what the request stores; the label is what the user reads. */
public record PostGradeScaleOption(String scaleCode, String label) {
}
