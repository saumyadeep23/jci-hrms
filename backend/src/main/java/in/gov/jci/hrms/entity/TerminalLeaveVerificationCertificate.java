package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

/** Leave Account verification certificate for a terminal settlement candidate. Content is immutable (DB trigger); only status/revoke metadata change. */
@Entity @Table(name = "terminal_leave_verification_certificates")
public class TerminalLeaveVerificationCertificate {
    public enum Status { VERIFIED, CONSUMED, REVOKED }
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "settlement_id", updatable = false) private TerminalSettlement settlement;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "employee_id", updatable = false) private Employee employee;
    @Column(name = "boundary_ledger_entry_id", updatable = false) private Long boundaryLedgerEntryId;
    @Column(name = "boundary_el_version", updatable = false) private Long boundaryElVersion;
    @Column(name = "boundary_hpl_version", updatable = false) private Long boundaryHplVersion;
    @Column(name = "verified_el_balance", nullable = false, updatable = false) private BigDecimal verifiedElBalance;
    @Column(name = "verified_hpl_balance", nullable = false, updatable = false) private BigDecimal verifiedHplBalance;
    @Column(name = "verified_el_days", nullable = false, updatable = false) private BigDecimal verifiedElDays;
    @Column(name = "verified_hpl_days", nullable = false, updatable = false) private BigDecimal verifiedHplDays;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "verifier_employee_id", updatable = false) private Employee verifier;
    @Column(name = "verifier_post", length = 200, updatable = false) private String verifierPost;
    @Column(name = "verifier_designation", length = 200, updatable = false) private String verifierDesignation;
    @Column(name = "competent_verifier_rule", nullable = false, updatable = false) private String competentVerifierRule;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private Status status = Status.VERIFIED;
    @Column(name = "verified_at", insertable = false, updatable = false) private Instant verifiedAt;
    @Column(name = "revoked_at") private Instant revokedAt;
    @Column(name = "revoke_reason", length = 500) private String revokeReason;
    @Column(length = 1000, updatable = false) private String remarks;
    protected TerminalLeaveVerificationCertificate() {}
    public TerminalLeaveVerificationCertificate(TerminalSettlement s, Long ledgerId, Long elVersion, Long hplVersion, BigDecimal elBalance, BigDecimal hplBalance,
                                                BigDecimal elDays, BigDecimal hplDays, Employee verifier, String post, String designation, String rule, String remarks) {
        this.settlement = s; this.employee = s.getEmployee(); this.boundaryLedgerEntryId = ledgerId; this.boundaryElVersion = elVersion; this.boundaryHplVersion = hplVersion;
        this.verifiedElBalance = elBalance; this.verifiedHplBalance = hplBalance; this.verifiedElDays = elDays; this.verifiedHplDays = hplDays;
        this.verifier = verifier; this.verifierPost = post; this.verifierDesignation = designation; this.competentVerifierRule = rule; this.remarks = remarks;
    }
    public Long getId() { return id; } public TerminalSettlement getSettlement() { return settlement; } public Status getStatus() { return status; }
    public Long getBoundaryLedgerEntryId() { return boundaryLedgerEntryId; } public Long getBoundaryElVersion() { return boundaryElVersion; } public Long getBoundaryHplVersion() { return boundaryHplVersion; }
    public BigDecimal getVerifiedElDays() { return verifiedElDays; } public BigDecimal getVerifiedHplDays() { return verifiedHplDays; }
    public BigDecimal getVerifiedElBalance() { return verifiedElBalance; } public BigDecimal getVerifiedHplBalance() { return verifiedHplBalance; }
    public Employee getVerifier() { return verifier; } public String getVerifierDesignation() { return verifierDesignation; } public String getCompetentVerifierRule() { return competentVerifierRule; }
    public void revoke(String reason) { status = Status.REVOKED; revokedAt = Instant.now(); revokeReason = reason; }
    public void consume() { status = Status.CONSUMED; }
}
