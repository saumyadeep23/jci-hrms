package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.time.Instant;

/** Published privacy notice. The browser receives its text but never chooses its version. */
@Entity
@Table(name = "privacy_notices")
public class PrivacyNotice {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, length = 80) private String code;
    @Column(nullable = false, length = 40) private String version;
    @Column(name = "notice_text", nullable = false, columnDefinition = "TEXT") private String noticeText;
    @Column(name = "contact_text", nullable = false, length = 500) private String contactText;
    @Column(name = "effective_from", nullable = false) private Instant effectiveFrom;
    @Column(name = "effective_to") private Instant effectiveTo;
    @Column(nullable = false) private boolean active;
    protected PrivacyNotice() { }
    public Long getId() { return id; } public String getCode() { return code; } public String getVersion() { return version; }
    public String getNoticeText() { return noticeText; } public String getContactText() { return contactText; }
    public Instant getEffectiveFrom() { return effectiveFrom; } public Instant getEffectiveTo() { return effectiveTo; } public boolean isActive() { return active; }
}
