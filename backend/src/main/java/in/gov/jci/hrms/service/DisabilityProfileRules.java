package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.DisabilityBand;
import in.gov.jci.hrms.entity.DisabilityTypeMaster;
import in.gov.jci.hrms.entity.EmployeeSocialProfile;
import in.gov.jci.hrms.exception.FieldErrorDetail;
import in.gov.jci.hrms.exception.FieldValidationException;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The one place the Onboarding form and the Edit Employee (HR) form write the Disability section - so both enforce identical rules:
 * <ul>
 *   <li>Not declared (isPwbd=false): type, legacy text, certified percentage, band and UDID are all cleared in the same write (DIS23/24).</li>
 *   <li>Declared: a current (active) Disability Type, a band (Below 40% / 40% and above) and a valid, unique UDID are required.
 *       The historical certified {@code disabilityPercentage} is never written here - it is preserved as recorded.</li>
 *   <li>Legacy leniency, so an unrelated edit is never blocked: a record that already declares disability may keep its stored (retired)
 *       type unchanged, and may keep having no UDID while its disability fields are left as they were - it is flagged for HR
 *       cleansing instead. Changing the type or band, or newly declaring disability, requires a UDID.</li>
 * </ul>
 * The self-service change-request path does NOT go through here (its process is unchanged); see EmployeeSocialProfileService.applyDisabilityParticulars.
 */
public final class DisabilityProfileRules {

    private DisabilityProfileRules() {
    }

    public static void applyFromForm(EmployeeSocialProfile profile, boolean isPwbd, String legacyDisabilityText, Long disabilityTypeId,
                                     DisabilityBand band, String udidRaw,
                                     Function<Long, DisabilityTypeMaster> typeLookup, Predicate<String> udidHeldByAnotherEmployee) {
        boolean wasPwbd = profile.isPwbd();
        DisabilityTypeMaster storedType = profile.getDisabilityTypeMaster();
        DisabilityBand storedBand = profile.effectiveDisabilityBand();
        String storedUdid = profile.getUdid();

        if (!isPwbd) {
            profile.setPwbd(false);
            profile.setDisabilityType(null);
            profile.setDisabilityTypeMaster(null);
            profile.setDisabilityPercentage(null);
            profile.setDisabilityBand(null);
            profile.setUdid(null);
            return;
        }

        List<FieldErrorDetail> errors = new ArrayList<>();

        DisabilityTypeMaster type = null;
        if (disabilityTypeId == null) {
            errors.add(new FieldErrorDetail("disabilityTypeId", "Disability type is required when disability is declared."));
        } else {
            type = typeLookup.apply(disabilityTypeId);
            boolean unchangedLegacy = storedType != null && storedType.getId().equals(disabilityTypeId);
            if (!type.isActive() && !unchangedLegacy) {
                errors.add(new FieldErrorDetail("disabilityTypeId", "This disability type has been retired; choose one of the current types."));
            }
        }

        if (band == null) {
            errors.add(new FieldErrorDetail("disabilityBand", "Disability percentage band is required when disability is declared."));
        }

        String udid = UdidSupport.normalise(udidRaw);
        boolean disabilityFieldsUnchanged = wasPwbd && type != null && storedType != null
                && storedType.getId().equals(type.getId()) && band != null && band == storedBand;
        if (udid == null) {
            boolean legacyMissingUdidTolerated = disabilityFieldsUnchanged && storedUdid == null;
            if (!legacyMissingUdidTolerated) {
                errors.add(new FieldErrorDetail("udid", "UDID is required when disability is declared."));
            }
        } else if (!UdidSupport.isValid(udid)) {
            errors.add(new FieldErrorDetail("udid", UdidSupport.MESSAGE));
        } else if (udidHeldByAnotherEmployee.test(udid)) {
            // Deliberately does not say whose, and never echoes the value.
            errors.add(new FieldErrorDetail("udid", "This UDID is already recorded for another employee."));
        }

        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }

        profile.setPwbd(true);
        profile.setDisabilityTypeMaster(type);
        if (legacyDisabilityText != null) {
            profile.setDisabilityType(legacyDisabilityText);
        }
        profile.setDisabilityBand(band);
        profile.setUdid(udid);
        // disabilityPercentage intentionally untouched: the historical certified value is preserved, never overwritten by the band.
    }
}
