package in.gov.jci.hrms.dto;
import in.gov.jci.hrms.entity.*; import java.time.Instant;
public record PermanentAddressChangeRequestResponse(Long id,String requestNumber,Long employeeId,String employeeName,EmployeeAddressResponse currentAddress,EmployeeAddressRequest proposedAddress,String reason,Long evidenceDocumentId,String evidenceFileName,String evidenceMimeType,PersonnelChangeRequestStatus status,Instant raisedAt,Long reviewedById,Instant reviewedAt,String reviewRemarks,Long version) {}
