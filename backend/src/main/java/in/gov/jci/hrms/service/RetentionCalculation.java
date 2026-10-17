package in.gov.jci.hrms.service;

import java.time.LocalDate;

public record RetentionCalculation(LocalDate retentionStartDate, LocalDate retentionUntil, String status) { }
