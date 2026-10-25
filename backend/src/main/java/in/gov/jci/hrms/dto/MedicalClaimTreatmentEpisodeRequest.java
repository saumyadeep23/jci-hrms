package in.gov.jci.hrms.dto;

import java.time.LocalDate;

public record MedicalClaimTreatmentEpisodeRequest(
        String treatmentDescription,
        String illnessLocation,
        LocalDate treatmentStartDate,
        LocalDate treatmentCompletionDate,
        boolean continuingTreatment
) {
}
