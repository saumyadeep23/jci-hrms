# Medical document extraction provider seam

Recorded: 24 October 2026, as part of MED-2 (see MEDICAL_WORKSPACE_IMPLEMENTATION_PLAN.md).

## What exists today

`MedicalDocumentExtractionProvider` (backend/src/main/java/in/gov/jci/hrms/service) is the only
seam for OCR/document-AI extraction of uploaded medical claim evidence. The only implementation
shipped is `UnavailableMedicalDocumentExtractionProvider`, which always returns
`ExtractionResult.unavailable("EXTRACTION_PROVIDER_UNAVAILABLE")` - it never fabricates a provider
name, date, invoice number, amount, or confidence score. Every `MedicalClaimDocument` uploaded
through the Medical Bill Workspace employee portal (MED-2) is therefore recorded with
`extractionStatus = UNAVAILABLE` and must be identified manually by the employee
(`POST .../documents/{documentId}/identify`).

This mirrors the `LivenessProvider`/`UnavailableLivenessProvider`/`MinivisionLivenessProvider`
pattern used for the biometric/device anti-spoofing gate (see
docs/security/BIOMETRIC_DEVICE_GATE.md) exactly: a plain interface, a fail-closed `@Component`
default selected via `@ConditionalOnMissingBean(name = "realMedicalDocumentExtractionProviderImpl")`,
and a real implementation (not yet written) that would register itself under that bean name,
config-flag-gated off by default.

## Why no real provider is wired

1. **No vendor has been evaluated or approved.** There is no OCR/document-AI integration anywhere
   in this codebase or `infra/` (confirmed by direct search as part of MED-2's design) - this
   would be a brand-new external dependency, not an existing one being extended.
2. **Data-handling decision required first.** CLAUDE.md's compliance notes flag this system as
   handling Aadhaar-adjacent data with STQC/CERT-In/MeitY expectations ahead of any production
   launch. Medical bills routinely contain patient names, diagnoses, prescriptions, and provider
   details - sending that content to an external OCR/document-AI service (even a reputable one)
   is a data-residency and data-processing-agreement decision for JCI to make explicitly, not an
   implementation detail for this codebase to default into. Until that decision is made and
   recorded (vendor, region of processing, retention, DPA), no real provider may be wired.
3. **Per MEDICAL_WORKFLOW_REQUIREMENTS.md point 1**, the requirement itself is explicit: "If no
   extraction provider is available, provide manual identification/entry and explicitly expose
   extraction as unavailable; do not simulate successful OCR or claim it is implemented." This
   seam, and its single fail-closed implementation, is that explicit exposure.

## Adding a real provider later

Add a `@Component("realMedicalDocumentExtractionProviderImpl") @Profile("!test")` bean of
`MedicalDocumentExtractionProvider`, gated behind its own configuration flag
(e.g. `hrms.medical.extraction.<vendor>.enabled`, off by default), following
`MinivisionLivenessProvider`'s shape: fail closed on any ambiguity (timeout, non-2xx, malformed
response, below-confidence-threshold field), never return a value it isn't confident the vendor
actually read off the document. Record the vendor, data flow, and retention decision in this file
before enabling it anywhere outside a test/sandbox environment.
