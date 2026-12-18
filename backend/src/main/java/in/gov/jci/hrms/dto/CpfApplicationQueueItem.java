package in.gov.jci.hrms.dto;

public record CpfApplicationQueueItem(CpfApplicationResponse application, String employeeName,
                                      String purposeName, boolean refundable) {
}
