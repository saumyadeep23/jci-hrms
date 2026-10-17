package in.gov.jci.hrms.dto;

import java.util.List;
import java.util.Map;

/** API read model for the official six-part e-Service Book; dates are already IST-formatted display values. */
public record EsbServiceBookReadModelDto(
        String employeeCode, String serviceBookNumber,
        PersonalDataDto partI, QualificationsDto partII, ServiceRecordsDto partIII,
        PostingsDto partIV, LtcHistoryDto partV, LeaveAccountDto partVI) {
    public record PersonalDataDto(String employeeCode, String fullName, String dateOfBirth, String dateOfJoining,
                                  String department, String designation, String currentPosting,
                                  String currentBasicPay, String serviceBookNumber) {}
    public record QualificationsDto(List<LedgerEventDto> approvedStudies) {}
    public record ServiceRecordsDto(List<LedgerEventDto> events) {}
    public record PostingsDto(List<LedgerEventDto> postings) {}
    public record LtcHistoryDto(List<LedgerEventDto> sanctions) {}
    /** Part VI combines the ESB summary events with the statutory EL/HPL transaction ledger. */
    public record LeaveAccountDto(List<LedgerEventDto> entries, List<LeaveAccountEntryDto> transactions) {}
    public record LeaveAccountEntryDto(Long id, String leaveType, String entryDate, String transactionType,
                                       String creditDays, String debitDays, String description,
                                       String sanctionReference, String recordedAtIst) {}
    public record LedgerEventDto(Long id, String eventCategory, Integer eventRank, String effectiveDate, String orderDate, String orderReference, Map<String,Object> eventSnapshot, String evidentiaryStatus, String workflowStatus, String createdAtIst) {}
}
