package in.gov.jci.hrms.dto;

import java.time.LocalDate;

public record BasReimportPreparationResult(LocalDate fromDate, LocalDate toDate, int punchesRemoved, int employeeDatesAffected) { }
