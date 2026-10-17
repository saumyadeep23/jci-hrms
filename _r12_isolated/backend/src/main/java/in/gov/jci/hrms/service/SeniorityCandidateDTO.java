package in.gov.jci.hrms.service;
import java.time.LocalDate;
public record SeniorityCandidateDTO(Long employeeId,String employeeCode,String fullName,int seniorityRank,String eligibilityStatus,LocalDate seniorityDate) {}
