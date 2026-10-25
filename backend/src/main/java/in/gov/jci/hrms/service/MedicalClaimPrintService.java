package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.MedicalClaimDocument;
import in.gov.jci.hrms.entity.MedicalClaimSubmission;
import in.gov.jci.hrms.entity.MedicalClaimSubmissionArtifact;
import in.gov.jci.hrms.entity.MedicalClaimSubmissionLine;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.MedicalClaimDocumentRepository;
import in.gov.jci.hrms.repository.MedicalClaimSubmissionArtifactRepository;
import in.gov.jci.hrms.repository.MedicalClaimSubmissionLineRepository;
import in.gov.jci.hrms.repository.MedicalClaimSubmissionRepository;
import in.gov.jci.hrms.util.AmountInWordsConverter;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;

/**
 * MED-3: renders the printable JCI-format medical reimbursement claim from the frozen
 * {@link MedicalClaimSubmission}/{@link MedicalClaimSubmissionLine} rows only - never recomputes
 * or re-derives values from the live, possibly-since-edited {@code MedicalClaimBillLine} rows.
 * Follows {@code TravelClaimBillService}'s exact shape: PDFBox (not a hand-authored JasperReports
 * template, since no .jrxml exists for this new form), one immutable artifact + content hash
 * persisted per render/download for audit, claim number and frozen version printed so the signed
 * physical bill can be reconciled with its digital submission
 * (MEDICAL_WORKFLOW_REQUIREMENTS.md point 3).
 */
@Service
public class MedicalClaimPrintService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final MedicalClaimPortalService claimPortalService;
    private final MedicalClaimSubmissionRepository submissionRepository;
    private final MedicalClaimSubmissionLineRepository submissionLineRepository;
    private final MedicalClaimSubmissionArtifactRepository artifactRepository;
    private final MedicalClaimDocumentRepository claimDocumentRepository;

    public MedicalClaimPrintService(MedicalClaimPortalService claimPortalService,
                                     MedicalClaimSubmissionRepository submissionRepository,
                                     MedicalClaimSubmissionLineRepository submissionLineRepository,
                                     MedicalClaimSubmissionArtifactRepository artifactRepository,
                                     MedicalClaimDocumentRepository claimDocumentRepository) {
        this.claimPortalService = claimPortalService;
        this.submissionRepository = submissionRepository;
        this.submissionLineRepository = submissionLineRepository;
        this.artifactRepository = artifactRepository;
        this.claimDocumentRepository = claimDocumentRepository;
    }

    /** The latest frozen version - convenience wrapper over {@link #downloadVersion}. */
    @Transactional
    public byte[] download(Long claimId, String employeeCode, String username) {
        MedicalClaim claim = claimPortalService.requireOwnedClaim(claimId, employeeCode);
        if (claim.getStatus() == ReimbursementClaimStatus.DRAFT) {
            throw new BusinessRuleViolationException(
                    "The printable medical claim is available only after submission");
        }
        MedicalClaimSubmission submission = submissionRepository.findTopByClaim_IdOrderByVersionDesc(claimId)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "No frozen submission is available for claim " + claimId));
        return renderAndAudit(claim, submission, username);
    }

    /**
     * Part A fix: a SPECIFIC historical version, not only the latest - "Historical PDFs and review
     * screens use the selected frozen version rather than mutable live records." Ownership is still
     * required; the version itself may be any one this claim ever froze, submitted or returned since.
     */
    @Transactional
    public byte[] downloadVersion(Long claimId, int version, String employeeCode, String username) {
        MedicalClaim claim = claimPortalService.requireOwnedClaim(claimId, employeeCode);
        MedicalClaimSubmission submission = submissionRepository.findByClaim_IdAndVersion(claimId, version)
                .orElseThrow(() -> new BusinessRuleViolationException("Claim " + claimId + " has no submission version " + version));
        return renderAndAudit(claim, submission, username);
    }

    private byte[] renderAndAudit(MedicalClaim claim, MedicalClaimSubmission submission, String username) {
        List<MedicalClaimSubmissionLine> lines = submissionLineRepository.findBySubmission_IdOrderByIdAsc(submission.getId());
        List<MedicalClaimDocument> documents = claimDocumentRepository.findByClaim_IdOrderByUploadedAtAsc(claim.getId());

        Instant now = Instant.now();
        byte[] pdf = render(claim, submission, lines, documents, now);

        artifactRepository.save(new MedicalClaimSubmissionArtifact(
                submission, sha256(pdf), now, claim.getEmployee(), username, now, pdf));
        return pdf;
    }

    private byte[] render(MedicalClaim claim, MedicalClaimSubmission submission, List<MedicalClaimSubmissionLine> lines,
                           List<MedicalClaimDocument> documents, Instant generatedAt) {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Employee employee = claim.getEmployee();

            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                float y = 800;
                y = title(cs, claim, submission, y);
                y = employeeBlock(cs, employee, y);
                y = beneficiaryBlock(cs, submission, y);
                y = treatmentBlock(cs, submission, y);
                y = billLinesTable(cs, lines, y);
                y = totalsBlock(cs, submission, y);
                y = documentManifest(cs, documents, y);
                declarationsAndFooter(cs, claim, submission, generatedAt, y);
            }
            doc.save(out);
            return out.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("Could not generate the printable medical claim PDF", ex);
        }
    }

    private float title(PDPageContentStream cs, MedicalClaim claim, MedicalClaimSubmission submission, float y) throws Exception {
        text(cs, 150, y, "THE JUTE CORPORATION OF INDIA LIMITED", 13, true);
        y -= 18;
        text(cs, 175, y, "MEDICAL REIMBURSEMENT CLAIM", 12, true);
        y -= 22;
        text(cs, 40, y, "Claim No.: " + safe(claim.getClaimNumber()) + "     Version: " + submission.getVersion()
                + "     Submitted: " + DateTimeFormatter.ofPattern("dd-MM-yyyy").withZone(IST).format(submission.getSubmittedAt()), 9, false);
        return y - 20;
    }

    private float employeeBlock(PDPageContentStream cs, Employee employee, float y) throws Exception {
        text(cs, 40, y, "Employee: " + safe(employee.getFullName()) + "  (" + safe(employee.getEmployeeCode()) + ")", 9, false);
        y -= 14;
        String designation = employee.getDesignation() != null ? safe(employee.getDesignation().getTitle()) : "-";
        String department = employee.getDepartment() != null ? safe(employee.getDepartment().getName()) : "-";
        text(cs, 40, y, "Designation: " + designation + "     Department: " + department, 9, false);
        return y - 20;
    }

    /** Reads only the frozen snapshot columns on {@code submission} - never the live claim/dependent, which may have changed since this version was frozen. */
    private float beneficiaryBlock(PDPageContentStream cs, MedicalClaimSubmission submission, float y) throws Exception {
        String age = ageAtTreatment(submission.getBeneficiaryDateOfBirth(), submission.getTreatmentStartDate());
        String beneficiary = safe(submission.getBeneficiaryName()) + " (" + submission.getBeneficiaryRelationship()
                + (age != null ? ", age " + age : "") + ")";
        text(cs, 40, y, "Beneficiary: " + beneficiary, 9, false);
        return y - 20;
    }

    private float treatmentBlock(PDPageContentStream cs, MedicalClaimSubmission submission, float y) throws Exception {
        text(cs, 40, y, "Treatment: " + safe(submission.getTreatmentDescription()), 9, false);
        y -= 14;
        text(cs, 40, y, "Illness location: " + safe(submission.getIllnessLocation())
                + "     Period: " + shortDate(submission.getTreatmentStartDate()) + " to " + shortDate(submission.getTreatmentCompletionDate())
                + (submission.isContinuingTreatment() ? "  (continuing)" : ""), 9, false);
        return y - 20;
    }

    private float billLinesTable(PDPageContentStream cs, List<MedicalClaimSubmissionLine> lines, float y) throws Exception {
        text(cs, 40, y, "ITEMIZED BILL", 10, true);
        y -= 16;
        float[] widths = {65, 140, 110, 65, 75};
        y = gridRow(cs, y, widths, new String[]{"CATEGORY", "ITEM", "PROVIDER", "DATE", "AMOUNT Rs."}, 16, true);
        for (MedicalClaimSubmissionLine line : lines) {
            y = gridRow(cs, y, widths, new String[]{
                    line.getCategory().name(), trim(safe(line.getItemName()), 24), trim(safe(line.getProviderName()), 18),
                    shortDate(line.getServiceDate()), money(line.getClaimedAmount())
            }, 14, false);
        }
        return y - 10;
    }

    private float totalsBlock(PDPageContentStream cs, MedicalClaimSubmission submission, float y) throws Exception {
        text(cs, 40, y, "Total claimed: " + money(submission.getTotalClaimedAmount())
                + "  (" + AmountInWordsConverter.toWords(submission.getTotalClaimedAmount()) + ")", 9, true);
        return y - 20;
    }

    private float documentManifest(PDPageContentStream cs, List<MedicalClaimDocument> documents, float y) throws Exception {
        text(cs, 40, y, "DOCUMENTS ENCLOSED (match pages of attached physical packet)", 10, true);
        y -= 16;
        for (MedicalClaimDocument document : documents) {
            String pages = document.getPageStart() != null
                    ? "pp. " + document.getPageStart() + "-" + (document.getPageEnd() != null ? document.getPageEnd() : document.getPageStart())
                    : "-";
            text(cs, 40, y, "- " + document.getDocumentType() + "  (" + pages + ")"
                    + (document.getProviderName() != null ? "  " + document.getProviderName() : ""), 8, false);
            y -= 12;
        }
        return y - 10;
    }

    private void declarationsAndFooter(PDPageContentStream cs, MedicalClaim claim, MedicalClaimSubmission submission,
                                        Instant generatedAt, float y) throws Exception {
        y = Math.min(y, 160);
        text(cs, 40, y, "I certify that the above particulars are true and that original invoices/prescriptions are enclosed.", 8, false);
        y -= 24;
        text(cs, 40, y, "Employee signature: ______________________________     Date: __________________", 9, false);
        y -= 24;
        text(cs, 40, y, "Bill Section receipt / verification: ____________________     Finance sanction: ____________________", 9, false);
        String footer = "Medical Claim " + safe(claim.getClaimNumber()) + " v" + submission.getVersion()
                + " | Generated from JCI HRMS | "
                + DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss 'IST'").withZone(IST).format(generatedAt);
        text(cs, 40, 20, footer, 6, false);
    }

    private String ageAtTreatment(LocalDate beneficiaryDateOfBirth, LocalDate treatmentStartDate) {
        if (beneficiaryDateOfBirth == null) {
            return null;
        }
        LocalDate asOf = treatmentStartDate != null ? treatmentStartDate : LocalDate.now();
        return String.valueOf(Period.between(beneficiaryDateOfBirth, asOf).getYears());
    }

    private float gridRow(PDPageContentStream cs, float y, float[] widths, String[] values, float height, boolean bold) throws Exception {
        float x = 40;
        for (int i = 0; i < widths.length; i++) {
            cs.addRect(x, y - height, widths[i], height);
            cs.stroke();
            text(cs, x + 2, y - height + 3, trim(safe(values[i]), (int) (widths[i] / 4)), 7, bold);
            x += widths[i];
        }
        return y - height;
    }

    private void text(PDPageContentStream cs, float x, float y, String value, float size, boolean bold) throws Exception {
        cs.setFont(new PDType1Font(bold ? Standard14Fonts.FontName.HELVETICA_BOLD : Standard14Fonts.FontName.HELVETICA), size);
        cs.beginText();
        cs.newLineAtOffset(x, y);
        cs.showText(safe(value));
        cs.endText();
    }

    private static String safe(Object value) {
        return value == null ? "-" : String.valueOf(value).replaceAll("[^\\x20-\\x7E]", "?").replaceAll("[\\r\\n]", " ");
    }

    private static String shortDate(LocalDate date) {
        return date == null ? "-" : DateTimeFormatter.ofPattern("dd/MM/yy").format(date);
    }

    private static String money(BigDecimal amount) {
        return amount == null ? "-" : amount.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    private static String trim(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, Math.max(1, maxLength - 1)) + ".";
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
