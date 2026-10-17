/**
 * Option lists and field rules shared by the two employee-record forms - Employee Onboarding and Edit Employee - so both offer the same
 * choices and apply the same validation (they mirror the backend: PersonNameRules, UdidSupport, DisabilityBand, the V146 enums).
 * Retired / legacy values are never offered for new selection but stay displayable (see the *Label helpers and withCurrent()).
 */
import type {
  BloodGroup,
  CourseType,
  DisabilityBand,
  DivisionClass,
  Gender,
  MaritalStatus,
  PastServiceOrganizationType,
  QualificationLevel,
  RecruitmentMode,
} from '../types/api'

export interface Option<T extends string> {
  value: T
  label: string
}

/** Appends the record's current value when it is no longer selectable, so an existing/legacy value is shown rather than blanked. */
export function withCurrent<T extends string>(options: Option<T>[], current: T | null | undefined, label: (v: T) => string): Option<T>[] {
  if (!current || options.some((o) => o.value === current)) return options
  return [...options, { value: current, label: `${label(current)} (legacy)` }]
}

const humanise = (v: string) => v.replace(/_/g, ' ').toLowerCase().replace(/\b\w/g, (c) => c.toUpperCase())

export const GENDER_OPTIONS: Option<Gender>[] = [
  { value: 'MALE', label: 'Male' },
  { value: 'FEMALE', label: 'Female' },
  { value: 'TRANSGENDER', label: 'Transgender' },
  { value: 'OTHER', label: 'Other' },
  { value: 'PREFER_NOT_TO_SAY', label: 'Prefer not to say' },
]

export const MARITAL_STATUS_OPTIONS: Option<MaritalStatus>[] = [
  { value: 'SINGLE', label: 'Single' },
  { value: 'MARRIED', label: 'Married' },
  { value: 'WIDOWED', label: 'Widowed' },
  { value: 'DIVORCED', label: 'Divorced' },
  { value: 'LEGALLY_SEPARATED', label: 'Legally Separated' },
  { value: 'OTHER', label: 'Other' },
]

/** The optional empty choice that replaces the former "Unknown" option (blood group stays optional). */
export const BLOOD_GROUP_PLACEHOLDER = 'Select blood group'
/** How a historical null/blank blood group is displayed. */
export const BLOOD_GROUP_NOT_RECORDED = 'Not recorded'

const BLOOD_GROUPS: BloodGroup[] = ['A_POSITIVE', 'A_NEGATIVE', 'B_POSITIVE', 'B_NEGATIVE', 'AB_POSITIVE', 'AB_NEGATIVE', 'O_POSITIVE', 'O_NEGATIVE']

export function bloodGroupLabel(value: string | null | undefined): string {
  return value ? value.replace('_', ' ') : BLOOD_GROUP_NOT_RECORDED
}

export const BLOOD_GROUP_OPTIONS: Option<BloodGroup>[] = BLOOD_GROUPS.map((value) => ({ value, label: bloodGroupLabel(value) }))

/** PROMOTION is not selectable: promotions are recorded through Post Movement, and the API rejects it on new writes. Legacy rows still display it. */
export const RECRUITMENT_MODE_OPTIONS: Option<RecruitmentMode>[] = [
  { value: 'DIRECT_RECRUITMENT', label: 'Direct Recruitment' },
  { value: 'DEPUTATION', label: 'Deputation' },
  { value: 'COMPASSIONATE', label: 'Compassionate' },
  { value: 'ABSORPTION', label: 'Absorption' },
]
export const recruitmentModeLabel = (v: RecruitmentMode) => humanise(v)

export const QUALIFICATION_LEVEL_OPTIONS: Option<QualificationLevel>[] = [
  { value: 'TENTH_SECONDARY', label: 'Tenth Secondary' },
  { value: 'TWELFTH_HIGHER_SECONDARY', label: 'Twelfth Higher Secondary' },
  { value: 'DIPLOMA', label: 'Diploma' },
  { value: 'GRADUATION', label: 'Graduation' },
  { value: 'POST_GRADUATION', label: 'Post Graduation' },
  { value: 'DOCTORATE_PHD', label: 'Doctorate Phd' },
  { value: 'PROFESSIONAL_CERTIFICATION', label: 'Professional Certification' },
  { value: 'CA_CMA_CS', label: 'CA/CMA/CS' },
  { value: 'OTHER', label: 'Other' },
]
export const qualificationLevelLabel = (v: QualificationLevel) => QUALIFICATION_LEVEL_OPTIONS.find((o) => o.value === v)?.label ?? humanise(v)

/** No "FCD" (or any other retired) division: history is preserved server-side, but new/edited records choose from these only. */
export const DIVISION_CLASS_OPTIONS: Option<DivisionClass>[] = [
  { value: 'DISTINCTION', label: 'Distinction' },
  { value: 'FIRST_CLASS', label: 'First Class' },
  { value: 'SECOND_CLASS', label: 'Second Class' },
  { value: 'PASS_CLASS', label: 'Pass Class' },
  { value: 'GRADE_A', label: 'Grade A' },
  { value: 'GRADE_B', label: 'Grade B' },
  { value: 'GRADE_C', label: 'Grade C' },
]
export const divisionClassLabel = (v: DivisionClass) => DIVISION_CLASS_OPTIONS.find((o) => o.value === v)?.label ?? humanise(v)

export const COURSE_TYPE_OPTIONS: Option<CourseType>[] = [
  { value: 'FULL_TIME', label: 'Full Time' },
  { value: 'PART_TIME', label: 'Part Time' },
  { value: 'DISTANCE_CORRESPONDENCE', label: 'Distance Correspondence' },
  { value: 'ONLINE', label: 'Online' },
  { value: 'PRIVATE', label: 'Private' },
]
export const courseTypeLabel = (v: CourseType) => COURSE_TYPE_OPTIONS.find((o) => o.value === v)?.label ?? humanise(v)

export const PAST_SERVICE_ORGANIZATION_TYPE_OPTIONS: Option<PastServiceOrganizationType>[] = [
  { value: 'CENTRAL_GOVT', label: 'Central Govt' },
  { value: 'STATE_GOVT', label: 'State Govt' },
  { value: 'CENTRAL_PSU', label: 'Central PSU' },
  { value: 'STATE_PSU', label: 'State PSU' },
  { value: 'AUTONOMOUS_BODY', label: 'Autonomous Body' },
  { value: 'DEFENCE_ARMY_NAVY_AIRFORCE', label: 'Defence Army Navy Airforce' },
  { value: 'PRIVATE_SECTOR', label: 'Private Sector' },
  { value: 'PSB', label: 'PSBs' },
  { value: 'PSI', label: 'PSIs' },
  { value: 'OTHER', label: 'Other' },
]
export const pastServiceOrganizationTypeLabel = (v: PastServiceOrganizationType) =>
  PAST_SERVICE_ORGANIZATION_TYPE_OPTIONS.find((o) => o.value === v)?.label ?? humanise(v)

/** The two-value disability band (V146). Double TA eligibility is derived from it on the server and never sent. */
export const DISABILITY_BAND_OPTIONS: Option<DisabilityBand>[] = [
  { value: 'BELOW_40', label: 'Below 40%' },
  { value: 'AT_LEAST_40', label: '40% and above' },
]
export const disabilityBandLabel = (v: DisabilityBand) => DISABILITY_BAND_OPTIONS.find((o) => o.value === v)?.label ?? v

// ---------------------------------------------------------------- person names (mirror of the backend PersonNameRules)

/** Unicode letters (and combining marks) with single internal spaces; no digits, hyphens, dots, apostrophes or other symbols. */
const NAME_PATTERN = /^[\p{L}\p{M}]+(?: [\p{L}\p{M}]+)*$/u

/** Trim and collapse internal whitespace to single spaces; blank becomes ''. */
export function normalisePersonName(value: string | null | undefined): string {
  return (value ?? '').trim().replace(/\s+/g, ' ')
}

/**
 * Field-level error for one name part, or null. First name is mandatory; middle and last are optional. Same message as the backend so the
 * two layers read identically. `required` false + blank is valid.
 */
export function personNameError(label: string, value: string | null | undefined, required: boolean): string | null {
  const normalised = normalisePersonName(value)
  if (normalised === '') return required ? `${label} is required.` : null
  return NAME_PATTERN.test(normalised) ? null : `${label} may contain letters and single spaces only (no digits, hyphens, dots, apostrophes or other symbols).`
}

export interface PersonNameErrors {
  firstName: string | null
  middleName: string | null
  lastName: string | null
}

/**
 * Validates the three name parts. When `original` is given (Edit Employee) only the parts that actually changed are checked strictly, so an
 * unrelated edit never blocks on an existing legacy name (e.g. one with a hyphen); the first name must still be present.
 */
export function validatePersonNames(
  names: { firstName: string; middleName?: string | null; lastName?: string | null },
  original?: { firstName?: string | null; middleName?: string | null; lastName?: string | null },
): PersonNameErrors {
  const changed = (now: string | null | undefined, then: string | null | undefined) => !original || normalisePersonName(now) !== normalisePersonName(then)
  return {
    firstName:
      normalisePersonName(names.firstName) === ''
        ? 'First name is required.'
        : changed(names.firstName, original?.firstName) ? personNameError('First name', names.firstName, true) : null,
    middleName: changed(names.middleName, original?.middleName) ? personNameError('Middle name', names.middleName, false) : null,
    lastName: changed(names.lastName, original?.lastName) ? personNameError('Last name', names.lastName, false) : null,
  }
}

export const hasNameErrors = (e: PersonNameErrors) => e.firstName !== null || e.middleName !== null || e.lastName !== null

// ---------------------------------------------------------------- UDID (mirror of the backend UdidSupport)

export const UDID_MAX_LENGTH = 18
export const UDID_MESSAGE = 'UDID must be 2 letters followed by 16 digits (18 characters, e.g. AB1234567890123456).'
const UDID_PATTERN = /^[A-Z]{2}\d{16}$/

/** Trims and upper-cases, exactly as the backend does (an inner space is therefore still a format error, not silently removed). */
export function normaliseUdid(value: string | null | undefined): string {
  return (value ?? '').trim().toUpperCase()
}

export function udidError(value: string | null | undefined, required: boolean): string | null {
  const normalised = normaliseUdid(value)
  if (normalised === '') return required ? 'UDID is required when a disability is declared.' : null
  return UDID_PATTERN.test(normalised) ? null : UDID_MESSAGE
}
