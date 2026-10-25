package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.MedicalClaimDocument;
import in.gov.jci.hrms.entity.MedicalInvoiceIdentity;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.MedicalClaimDocumentRepository;
import in.gov.jci.hrms.repository.MedicalInvoiceIdentityRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * MED-9: canonical invoice identity = normalized(issuer provider name) + normalized(invoice
 * number) + document date - deliberately NOT including the amount, reserved transactionally
 * across the WHOLE system (every employee, every claim) the moment an employee records those
 * fields via {@code MedicalClaimDocumentService.identify()}.
 *
 * <p><b>Part A independent verification fix</b>: the amount was originally part of the canonical
 * key itself, which meant a second claim re-entering the SAME invoice with a DIFFERENT (altered)
 * amount built a DIFFERENT key and sailed straight past the duplicate check - exactly the "change
 * the amount to bypass it" bypass this feature exists to prevent. The stable identity fields
 * (issuer + invoice number + date) now gate the match on their own; the amount is carried only as
 * corroborating evidence, surfaced in the collision message for a reviewer to judge, never
 * silently treated as if it made the two invoices different. A document with no recorded invoice
 * number is never reserved - see V260's migration comment for why that is a documented gap, not a
 * silent exception. Multi-page invoices are one document (one identity), never counted per page.
 */
@Service
public class MedicalInvoiceIdentityService {

    private final MedicalInvoiceIdentityRepository identityRepository;
    private final MedicalClaimDocumentRepository documentRepository;

    public MedicalInvoiceIdentityService(MedicalInvoiceIdentityRepository identityRepository,
                                          MedicalClaimDocumentRepository documentRepository) {
        this.identityRepository = identityRepository;
        this.documentRepository = documentRepository;
    }

    /** Called from MedicalClaimDocumentService.identify() - never from upload(), since no extraction provider exists. */
    @Transactional
    public void reserve(MedicalClaimDocument document, String providerName, String invoiceNumber, LocalDate documentDate, BigDecimal amount) {
        if (invoiceNumber == null || invoiceNumber.isBlank() || providerName == null || providerName.isBlank()
                || documentDate == null || amount == null) {
            // Cannot build a canonical identity without all four fields - left unreserved, not guessed at.
            return;
        }
        String canonicalKey = canonicalKey(providerName, invoiceNumber, documentDate);

        identityRepository.findActiveByCanonicalKey(canonicalKey).ifPresent(existing -> {
            if (!existing.getClaimDocument().getId().equals(document.getId())) {
                boolean amountDiffers = existing.getAmount().compareTo(amount) != 0;
                throw new BusinessRuleViolationException(
                        "DUPLICATE_INVOICE_DETECTED: an invoice from " + providerName + " numbered " + invoiceNumber
                                + " dated " + documentDate + " is already reserved by claim document " + existing.getClaimDocument().getId()
                                + (amountDiffers
                                        ? " at amount " + existing.getAmount() + " (this attempt claims " + amount
                                                + " - the differing amount does NOT make this a different invoice; investigate before proceeding)"
                                        : " at the same amount " + existing.getAmount())
                                + " - resolve the collision before proceeding, do not re-enter different values to bypass it");
            }
        });

        // One row per document, always - corrected in place (never released+reinserted, which
        // would collide with the per-document uniqueness on claim_document_id). A same-document
        // amount correction (the employee fixing their own typo) is always allowed here - the
        // cross-document check above is what actually guards against a changed-amount bypass.
        Optional<MedicalInvoiceIdentity> existingForDocument = identityRepository.findByClaimDocument_Id(document.getId());
        if (existingForDocument.isPresent() && existingForDocument.get().getCanonicalKey().equals(canonicalKey)
                && existingForDocument.get().getAmount().compareTo(amount) == 0 && !existingForDocument.get().isReleased()) {
            return; // Idempotent re-identify with unchanged values on the same document.
        }

        try {
            if (existingForDocument.isPresent()) {
                existingForDocument.get().reReserve(canonicalKey, providerName, invoiceNumber, documentDate, amount, Instant.now());
                identityRepository.saveAndFlush(existingForDocument.get());
            } else {
                identityRepository.save(new MedicalInvoiceIdentity(canonicalKey, document, providerName, invoiceNumber,
                        documentDate, amount, Instant.now()));
            }
        } catch (DataIntegrityViolationException raceLost) {
            throw new BusinessRuleViolationException(
                    "DUPLICATE_INVOICE_DETECTED: this invoice was reserved by another submission at the same moment - refresh and retry");
        }
    }

    /** MED-5/6 reject actions: frees every document's invoice identity on a rejected claim for legitimate reuse. */
    @Transactional
    public void releaseAllForClaim(Long claimId, String reason) {
        List<MedicalClaimDocument> documents = documentRepository.findByClaim_IdOrderByUploadedAtAsc(claimId);
        for (MedicalClaimDocument document : documents) {
            identityRepository.findByClaimDocument_Id(document.getId())
                    .filter(i -> !i.isReleased())
                    .ifPresent(i -> i.release(reason));
        }
    }

    /** MED-2's document remove() (DRAFT-only): frees the identity so the invoice can be re-entered correctly. */
    @Transactional
    public void releaseForDocument(Long claimDocumentId, String reason) {
        identityRepository.findByClaimDocument_Id(claimDocumentId)
                .filter(i -> !i.isReleased())
                .ifPresent(i -> i.release(reason));
    }

    private String canonicalKey(String providerName, String invoiceNumber, LocalDate documentDate) {
        return normalize(providerName) + "|" + normalize(invoiceNumber) + "|" + documentDate;
    }

    private String normalize(String value) {
        return value.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
    }
}
