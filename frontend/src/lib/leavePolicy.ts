import type { LeavePolicyCategory, LeavePolicyField } from '../types/api'

/** Pay consequence the leave policy assigns (Payroll computes the salary; Leave only publishes the consequence). */
export const PAY_LABELS: Record<string, string> = {
  PAID: 'Full pay (leave salary)',
  HALF_PAY: 'Half pay',
  UNPAID: 'Without pay',
  SPECIAL_PAID: 'Special paid leave',
  PAY_TREATMENT_UNCONFIRMED: 'Pay treatment not yet confirmed by the policy',
}

export const ACCOUNTING_LABELS: Record<string, string> = {
  BALANCE: 'Debited from the leave balance',
  NON_DEBIT: 'Special leave - no balance is debited',
  ADVANCE_HPL: 'Half Pay Leave taken in advance - settled against HPL credited later',
}

export const EVIDENCE_LABELS: Record<string, string> = {
  BIRTH_CERTIFICATE: 'Child’s date-of-birth certificate',
  SPECIALIST_CERTIFICATE: 'Documents certified by a specialist doctor',
  MEDICAL_CERTIFICATE: 'Medical certificate',
  RMP_CERTIFICATE: 'Registered Medical Practitioner certificate',
  CHILD_ILLNESS_EVIDENCE: 'Evidence of the child’s hospitalisation / serious illness',
  ADOPTION_EVIDENCE: 'Evidence of valid adoption and the child’s age',
  FITNESS_CERTIFICATE: 'Medical certificate of fitness',
  COURSE_ADMISSION: 'Proof of admission / course details',
  STUDY_REPORT: 'Report on the assignments carried out during study leave',
}

export const PHASE_LABELS: Record<string, string> = {
  SUBMISSION: 'needed to submit',
  SANCTION: 'needed before sanction',
  RESUMPTION: 'needed on rejoining duty',
}

/** Business-friendly wording of the stable reason codes returned by the backend (the code itself is shown alongside for support). */
export const REASON_MESSAGES: Record<string, string> = {
  MEDICAL_CERTIFICATE_REQUIRED: 'A medical certificate is required for Medical Commuted Leave exceeding 3 days.',
  COMMUTED_LEAVE_CATEGORY_REQUIRED: 'Choose the category for your Commuted Leave application.',
  GENDER_NOT_ELIGIBLE: 'This leave is not admissible for your recorded gender under the leave policy.',
  INSUFFICIENT_SERVICE: 'You have not yet completed the qualifying service this leave requires.',
  AGE_LIMIT_EXCEEDED: 'You are above the age limit for this leave.',
  LEAVE_NOT_APPLICABLE_TO_CATEGORY: 'This leave is not applicable to your employment category.',
  EMPLOYMENT_CATEGORY_NOT_CONFIGURED: 'Your employment category is not recorded - please contact Personnel.',
  CHILDREN_LIMIT_EXCEEDED: 'This leave is admissible for the first two surviving children only.',
  CHILD_AGE_LIMIT: 'The child’s age does not meet the limit for this leave.',
  SPELL_EXCEEDS_MAXIMUM: 'The period exceeds the maximum allowed at a time.',
  SPELL_BELOW_MINIMUM: 'The period is shorter than the minimum spell allowed.',
  SPELL_COUNT_EXCEEDED: 'The permitted number of spells has been used.',
  ANNUAL_LIMIT_EXCEEDED: 'The yearly limit for this leave would be exceeded.',
  CAREER_LIMIT_EXCEEDED: 'The limit for the entire service would be exceeded.',
  INSUFFICIENT_ADVANCE_NOTICE: 'This leave must be applied for earlier than you have.',
  OUTSIDE_EVENT_WINDOW: 'The dates fall outside the period the policy allows around the event.',
  EVENT_DATE_REQUIRED: 'Please enter the date of the event.',
  EL_BALANCE_AVAILABLE: 'This leave is admissible only when there is no Earned Leave at your credit.',
  HPL_BALANCE_AVAILABLE: 'This leave is admissible only when there is no Half Pay Leave at your credit.',
  SUSPENSION_OR_PROCEEDINGS_PENDING: 'Not admissible while under suspension or disciplinary proceedings.',
  SANCTION_AUTHORITY_NOT_CONFIRMED: 'The competent authority for this leave is not yet defined; it cannot be submitted.',
  PERSONNEL_CLEARANCE_REQUIRED: 'The Personnel Department’s clearance is pending.',
  EVIDENCE_REQUIRED: 'A required supporting document is missing.',
  EVIDENCE_NOT_VERIFIED: 'A supporting document has not been verified yet.',
  COMPENSATORY_WORK_NOT_RECORDED: 'No qualifying work on a weekly off / holiday is recorded for that date.',
  WORKED_DATE_ALREADY_COMPENSATED: 'Compensatory leave was already applied for that day’s work.',
  SCL_GROUND_REQUIRED: 'Choose one of the listed grounds.',
  EOL_PURPOSE_REQUIRED: 'Choose the purpose of the Extraordinary Leave.',
  EOL_OTHER_LEAVE_ADMISSIBLE: 'Extraordinary Leave is granted when no other kind of leave is admissible, or when you have applied for it in writing.',
  LND_EXCEEDS_FUTURE_HPL_ACCRUAL: 'Leave Not Due cannot exceed the Half Pay Leave you are likely to earn before superannuation at 58 years (and never 360 days).',
  LND_TEMPORARY_STAFF_ILLNESS_REQUIRED: 'Temporary staff may be granted Leave Not Due for TB, leprosy, cancer, mental illness or a disease requiring prolonged treatment.',
  LND_TEMPORARY_STAFF_SERVICE_INSUFFICIENT: 'Temporary staff need at least one year of continuous service for Leave Not Due.',
  EDUCATIONAL_RESIDUAL_SERVICE_BELOW_3_YEARS: 'Validation Failed: Applicant has less than 3 years of residual service prior to retirement at 58 years (Clause 6.3(b)).',
  SCL_LIMIT_EXCEEDED: 'The period exceeds what this Special Casual Leave ground allows.',
  SCL_ANNUAL_LIMIT_EXCEEDED: 'The calendar-year limit for this Special Casual Leave ground would be exceeded.',
  SCL_PROCEDURE_REQUIRED: 'Choose the family-planning procedure.',
  SCL_REPRESENTATION_LEVEL_REQUIRED: 'State the level of representation.',
  SCL_ELECTION_DETAILS_REQUIRED: 'Give the polling day and confirm the franchise is exercised outside the station.',
  SCL_ELECTION_ONE_DAY: 'Election leave is exactly one day - the polling day.',
  SCL_SHUTDOWN_PERIOD_REQUIRED: 'Give the period of the notified shutdown.',
  SCL_EXCEEDS_SHUTDOWN_PERIOD: 'The leave must lie within the notified shutdown period.',
  SCL_PURPOSE_REQUIRED: 'State the purpose (conference, specialised training or assistive fitting).',
  DIFFERENTLY_ABLED_NOT_ESTABLISHED: 'No verified PWBD certificate is on your record, so this ground cannot be used.',
  NOT_STAFF_LEVEL: 'Casual Compensatory Leave is for staff-level (non-executive) employees only.',
  CADRE_NOT_DETERMINABLE: 'Your grade / cadre is not recorded - please contact Personnel.',
  LEAVE_TYPE_NOT_AVAILABLE: 'This kind of leave is not available for new applications.',
  CONVERSION_WINDOW_EXPIRED: 'A conversion must be applied for within 30 calendar days of joining duty after the leave.',
  CONVERSION_BEFORE_RETURN: 'A conversion can be requested only after you have joined duty following the leave.',
  CONVERSION_NOT_ELIGIBLE: 'Only a sanctioned leave can be converted.',
  CONVERSION_ALREADY_REQUESTED: 'A conversion request already exists for this leave.',
  CONVERSION_ROUTE_SNAPSHOT_MISSING: 'The original sanction route is not on record, so this leave cannot be converted online.',
}

export function friendlyReason(code: string | null | undefined, fallback: string | null | undefined): string {
  if (code && REASON_MESSAGES[code]) return REASON_MESSAGES[code]
  return fallback ?? 'This application does not meet the leave policy.'
}

/** Split a backend "CODE: text" message. */
export function splitReason(message: string | null | undefined): { code: string | null; text: string } {
  const m = message?.match(/^([A-Z][A-Z0-9_]+): (.*)$/s)
  return m ? { code: m[1], text: m[2] } : { code: null, text: message ?? '' }
}

/** True for categories whose approved days are not debited from any balance (special leave): no numeric balance is ever shown for them. */
export function isNonDebit(category: LeavePolicyCategory | undefined): boolean {
  return category?.accountingMode === 'NON_DEBIT' || category?.accountingMode === 'ADVANCE_HPL'
}

/** Details object sent to the backend: only fields the category asks for, empty values dropped, booleans kept as booleans. */
export function buildCategoryDetails(fields: LeavePolicyField[], values: Record<string, unknown>): Record<string, unknown> | null {
  const out: Record<string, unknown> = {}
  for (const f of fields) {
    const v = values[f.key]
    if (f.type === 'boolean') { if (v === true) out[f.key] = true; continue }
    if (v === undefined || v === null || String(v).trim() === '') continue
    out[f.key] = f.type === 'child' ? Number(v) : v
  }
  return Object.keys(out).length ? out : null
}

/** Required fields still empty (UX only - the backend validates). */
export function missingRequired(fields: LeavePolicyField[], values: Record<string, unknown>): string[] {
  return fields.filter((f) => f.required && (f.type === 'boolean' ? values[f.key] !== true : values[f.key] === undefined || String(values[f.key]).trim() === '')).map((f) => f.label)
}

export function humanise(code: string): string {
  return code.replace(/_/g, ' ').toLowerCase().replace(/^./, (c) => c.toUpperCase())
}
