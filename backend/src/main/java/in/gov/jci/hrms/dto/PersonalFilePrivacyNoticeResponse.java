package in.gov.jci.hrms.dto;
import java.time.Instant;
public record PersonalFilePrivacyNoticeResponse(String code, String version, String noticeText, String contactText, Instant effectiveFrom) { }
