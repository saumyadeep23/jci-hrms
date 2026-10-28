package in.gov.jci.hrms.dto;

import java.time.LocalDate;
import java.util.List;

public record BirthdayWallResponse(LocalDate windowStart, LocalDate windowEnd, List<Entry> today, List<Entry> upcoming) {
    public record Entry(String fullName, String designation, String placeOfPosting, LocalDate birthday) {}
}
