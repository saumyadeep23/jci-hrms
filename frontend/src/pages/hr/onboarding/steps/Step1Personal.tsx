import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../../api/client'
import { formatDate } from '../../../../lib/date'
import { DatePicker } from '../../../../components/common/DatePicker'
import { FieldError, errorInputClass } from '../../../../components/common/ui'
import {
  BLOOD_GROUP_OPTIONS,
  BLOOD_GROUP_PLACEHOLDER,
  DISABILITY_BAND_OPTIONS,
  GENDER_OPTIONS,
  MARITAL_STATUS_OPTIONS,
  UDID_MAX_LENGTH,
  normaliseUdid,
  udidError,
  validatePersonNames,
} from '../../../../lib/employeeOptions'
import type {
  BloodGroup,
  DisabilityBand,
  DisabilityTypeOption,
  Gender,
  MaritalStatus,
  OnboardingPersonalDetailsRequest,
  Salutation,
  SocialCategory,
} from '../../../../types/api'
import type { LocalSocialProfile } from '../onboardingTypes'

const PAN_PATTERN = /^[A-Z]{5}[0-9]{4}[A-Z]$/
const AADHAAR_PATTERN = /^[0-9]{12}$/
const ISO_DATE = /^(\d{4})-(\d{2})-(\d{2})/
const MIN_AGE_YEARS = 18

function maskAadhaar(value: string): string {
  if (value.length !== 12) return ''
  return `XXXX-XXXX-${value.slice(8)}`
}

/** Built via the local-time Date constructor (not `new Date(isoString)`) to avoid the UTC-midnight day-shift a date-only string is prone to - see lib/date.ts. */
function retirementPreview(dateOfBirth: string): string | null {
  const match = ISO_DATE.exec(dateOfBirth)
  if (!match) return null
  const [, year, month, day] = match
  const retirement58 = new Date(Number(year) + 58, Number(month) - 1, Number(day))
  return formatDate(retirement58)
}

/** null when dateOfBirth is empty/unparseable (nothing to validate yet) - not a validation failure by itself, that's `required`'s job. */
function ageYears(dateOfBirth: string): number | null {
  const match = ISO_DATE.exec(dateOfBirth)
  if (!match) return null
  const [, year, month, day] = match
  const dob = new Date(Number(year), Number(month) - 1, Number(day))
  const today = new Date()
  let age = today.getFullYear() - dob.getFullYear()
  const hasHadBirthdayThisYear = today.getMonth() > dob.getMonth() || (today.getMonth() === dob.getMonth() && today.getDate() >= dob.getDate())
  if (!hasHadBirthdayThisYear) age -= 1
  return age
}

/** PIMS_SPEC.md Onboarding Step 1: Personal Details. */
export function Step1Personal({
  value,
  onChange,
  socialProfile,
  onSocialProfileChange,
}: {
  value: OnboardingPersonalDetailsRequest
  onChange: (next: OnboardingPersonalDetailsRequest) => void
  socialProfile: LocalSocialProfile
  onSocialProfileChange: (next: LocalSocialProfile) => void
}) {
  const preview = retirementPreview(value.dateOfBirth)
  const age = ageYears(value.dateOfBirth)
  const dobError = age !== null && age < MIN_AGE_YEARS ? `Must be at least ${MIN_AGE_YEARS} years old (currently ${age}).` : null
  // Same name rules as Edit Employee and the server (first name mandatory; middle/last optional; letters + single spaces only).
  const nameErrors = validatePersonNames(value)
  const [udidTouched, setUdidTouched] = useState(false)
  const udidProblem = socialProfile.isPwbd ? udidError(socialProfile.udid, true) : null
  const showUdidError = udidProblem !== null && (udidTouched || socialProfile.udid !== '')
  const panError = value.panNumber !== '' && !PAN_PATTERN.test(value.panNumber) ? 'Invalid PAN format (e.g. ABCDE1234F).' : null

  // Placeholder only, never auto-filled into the actual value: the real
  // number is resolved fresh server-side at draft finalize time (see
  // EmployeeService.generateNextCpfAcNo()'s javadoc), so a value fetched
  // here could go stale by submit time and collide with one assigned to
  // someone else in the meantime. Left blank, the server auto-assigns.
  const nextCpfAcNoQuery = useQuery({
    queryKey: ['employees', 'next-cpf-ac-no'],
    queryFn: async () => (await apiClient.get<{ nextCpfAcNo: string }>('/v1/employees/next-cpf-ac-no')).data.nextCpfAcNo,
    staleTime: 0,
  })

  // Controlled Disability Type dropdown source (V127) - the backend master
  // is authoritative, never hard-coded here (Spec Section 83/89).
  const disabilityTypesQuery = useQuery({
    queryKey: ['master', 'disability-types'],
    queryFn: async () => (await apiClient.get<DisabilityTypeOption[]>('/v1/master/disability-types')).data,
  })
  const religionsQuery = useQuery({ queryKey: ['master', 'religions'], queryFn: async () => (await apiClient.get('/v1/master/religions')).data })
  const languagesQuery = useQuery({ queryKey: ['master', 'languages'], queryFn: async () => (await apiClient.get('/v1/master/languages')).data })
  const selectedReligion = (religionsQuery.data ?? []).find((option: { id: number }) => option.id === value.religionId) as { minorityClassification?: string } | undefined
  const minorityClassification = selectedReligion?.minorityClassification ?? 'NOT_DETERMINABLE'

  return (
    <div className="space-y-4">
    <div className="grid grid-cols-2 gap-3">
      <div>
        <label className="mb-1 block text-xs font-medium text-slate-600">Salutation</label>
        <select
          value={value.salutation}
          onChange={(e) => onChange({ ...value, salutation: e.target.value as Salutation })}
          className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
        >
          <option value="MR">Mr</option>
          <option value="MS">Ms</option>
          <option value="MRS">Mrs</option>
          <option value="DR">Dr</option>
        </select>
      </div>
      <div>
        <label htmlFor="onboarding-gender" className="mb-1 block text-xs font-medium text-slate-600">Gender</label>
        <select
          id="onboarding-gender"
          value={value.gender}
          onChange={(e) => onChange({ ...value, gender: e.target.value as Gender })}
          className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
        >
          {GENDER_OPTIONS.map((o) => (
            <option key={o.value} value={o.value}>
              {o.label}
            </option>
          ))}
        </select>
      </div>

      <div>
        <label htmlFor="onboarding-first-name" className="mb-1 block text-xs font-medium text-slate-600">First Name</label>
        <input
          id="onboarding-first-name"
          required
          aria-invalid={value.firstName !== '' && nameErrors.firstName !== null}
          value={value.firstName}
          onChange={(e) => onChange({ ...value, firstName: e.target.value })}
          className={`w-full rounded-md border border-slate-300 px-3 py-2 text-sm ${errorInputClass(value.firstName !== '' && nameErrors.firstName !== null)}`}
        />
        <FieldError message={value.firstName !== '' ? nameErrors.firstName : null} />
      </div>
      <div>
        <label htmlFor="onboarding-middle-name" className="mb-1 block text-xs font-medium text-slate-600">Middle Name (optional)</label>
        <input
          id="onboarding-middle-name"
          aria-invalid={nameErrors.middleName !== null}
          value={value.middleName ?? ''}
          onChange={(e) => onChange({ ...value, middleName: e.target.value })}
          className={`w-full rounded-md border border-slate-300 px-3 py-2 text-sm ${errorInputClass(nameErrors.middleName !== null)}`}
        />
        <FieldError message={nameErrors.middleName} />
      </div>
      <div>
        <label htmlFor="onboarding-last-name" className="mb-1 block text-xs font-medium text-slate-600">Last Name (optional)</label>
        <input
          id="onboarding-last-name"
          aria-invalid={nameErrors.lastName !== null}
          value={value.lastName ?? ''}
          onChange={(e) => onChange({ ...value, lastName: e.target.value })}
          className={`w-full rounded-md border border-slate-300 px-3 py-2 text-sm ${errorInputClass(nameErrors.lastName !== null)}`}
        />
        <FieldError message={nameErrors.lastName} />
      </div>

      <div>
        <label className="mb-1 block text-xs font-medium text-slate-600">Date of Birth</label>
        <DatePicker value={value.dateOfBirth} onChange={(v) => onChange({ ...value, dateOfBirth: v })} hasError={dobError !== null} />
        <FieldError message={dobError} />
        {!dobError && preview && (
          <p className="mt-1 text-[11px] text-slate-400">
            Indicative superannuation (58 yrs, Regular cadre): {preview}. Directors and service extensions may differ - final date is
            computed at activation.
          </p>
        )}
      </div>
      <div>
        <label htmlFor="onboarding-marital-status" className="mb-1 block text-xs font-medium text-slate-600">Marital Status</label>
        <select
          id="onboarding-marital-status"
          value={value.maritalStatus}
          onChange={(e) => onChange({ ...value, maritalStatus: e.target.value as MaritalStatus })}
          className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
        >
          {MARITAL_STATUS_OPTIONS.map((o) => (
            <option key={o.value} value={o.value}>
              {o.label}
            </option>
          ))}
        </select>
      </div>

      <div>
        <label htmlFor="onboarding-blood-group" className="mb-1 block text-xs font-medium text-slate-600">Blood Group</label>
        <select
          id="onboarding-blood-group"
          value={value.bloodGroup ?? ''}
          onChange={(e) => onChange({ ...value, bloodGroup: (e.target.value || null) as BloodGroup | null })}
          className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
        >
          <option value="">{BLOOD_GROUP_PLACEHOLDER}</option>
          {BLOOD_GROUP_OPTIONS.map((o) => (
            <option key={o.value} value={o.value}>
              {o.label}
            </option>
          ))}
        </select>
      </div>
      <div>
        <label className="mb-1 block text-xs font-medium text-slate-600">Nationality</label>
        <input
          required
          value={value.nationality}
          onChange={(e) => onChange({ ...value, nationality: e.target.value })}
          className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
        />
      </div>
      <div>
        <label className="mb-1 block text-xs font-medium text-slate-600">PAN Number</label>
        <input
          required
          maxLength={10}
          value={value.panNumber}
          onChange={(e) => onChange({ ...value, panNumber: e.target.value.toUpperCase() })}
          className={`w-full rounded-md border border-slate-300 px-3 py-2 text-sm uppercase ${errorInputClass(panError !== null)}`}
          placeholder="ABCDE1234F"
        />
        <FieldError message={panError} />
      </div>
      <div>
        <label className="mb-1 block text-xs font-medium text-slate-600">CPF A/C No.</label>
        <input
          maxLength={20}
          value={value.cpfAcNo}
          onChange={(e) => onChange({ ...value, cpfAcNo: e.target.value })}
          className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          placeholder={nextCpfAcNoQuery.data ? `e.g. ${nextCpfAcNoQuery.data} (leave blank to auto-assign)` : 'Leave blank to auto-assign'}
        />
        <p className="mt-1 text-[11px] text-slate-400">Only fill this in for an existing legacy PF ledger number - otherwise the next number is assigned automatically.</p>
      </div>
      <div>
        <label className="mb-1 block text-xs font-medium text-slate-600">UAN (Universal Account Number)</label>
        <input
          maxLength={12}
          inputMode="numeric"
          value={value.uanNo ?? ''}
          onChange={(e) => onChange({ ...value, uanNo: e.target.value.replace(/\D/g, '').slice(0, 12) })}
          className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          placeholder="e.g. 101234567890"
        />
      </div>
      <div>
        <label className="mb-1 block text-xs font-medium text-slate-600">Aadhaar Number</label>
        <input
          maxLength={12}
          inputMode="numeric"
          value={value.aadhaarNumber ?? ''}
          onChange={(e) => onChange({ ...value, aadhaarNumber: e.target.value.replace(/\D/g, '').slice(0, 12) })}
          className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
        />
        {value.aadhaarNumber && AADHAAR_PATTERN.test(value.aadhaarNumber) && (
          <p className="mt-1 text-[11px] text-slate-400">Will be stored masked as {maskAadhaar(value.aadhaarNumber)}</p>
        )}
      </div>

      <div>
        <label className="mb-1 block text-xs font-medium text-slate-600">Personal Email</label>
        <input
          required
          type="email"
          value={value.personalEmail}
          onChange={(e) => onChange({ ...value, personalEmail: e.target.value })}
          className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
        />
      </div>
      <div>
        <label className="mb-1 block text-xs font-medium text-slate-600">Official Email (@jcimail.in)</label>
        <input
          type="email"
          value={value.officialEmail ?? ''}
          onChange={(e) => onChange({ ...value, officialEmail: e.target.value })}
          className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
        />
      </div>
      <div>
        <label className="mb-1 block text-xs font-medium text-slate-600">Phone</label>
        <input
          required
          maxLength={10}
          inputMode="numeric"
          value={value.phone}
          onChange={(e) => onChange({ ...value, phone: e.target.value.replace(/\D/g, '').slice(0, 10) })}
          className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
        />
      </div>
      <div>
        <label className="mb-1 block text-xs font-medium text-slate-600">Official Mobile</label>
        <input
          value={value.officialMobile ?? ''}
          onChange={(e) => onChange({ ...value, officialMobile: e.target.value })}
          className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
        />
      </div>
    </div>

    <div className="rounded-md border border-slate-200 p-3">
      <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">
        Personal &amp; Bio-Data - Reservation / Social Profile
      </p>
      <div className="grid grid-cols-2 gap-3">
        <div><label htmlFor="onboarding-religion" className="mb-1 block text-xs font-medium text-slate-600">Religion</label><select required id="onboarding-religion" disabled={religionsQuery.isPending} value={value.religionId ?? ''} onChange={e => onChange({ ...value, religionId: e.target.value ? Number(e.target.value) : null })} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"><option value="">{religionsQuery.isPending ? 'Loading…' : 'Select…'}</option>{(religionsQuery.data ?? []).map((option: { id:number; label?:string; name?:string; religionName?:string }) => <option key={option.id} value={option.id}>{option.label ?? option.name ?? option.religionName}</option>)}</select>{religionsQuery.isError && <p role="alert" className="mt-1 text-xs text-red-600">Religion options could not be loaded.</p>}</div>
        <div><p className="mb-1 text-xs font-medium text-slate-600">National Minority Classification</p><output aria-label="National Minority Classification" className="block w-full rounded-md border border-slate-200 bg-slate-50 px-3 py-2 text-sm text-slate-600">{minorityClassification.replaceAll('_', ' ')}</output></div>
        <div><label htmlFor="onboarding-mother-language" className="mb-1 block text-xs font-medium text-slate-600">Mother Language</label><select required id="onboarding-mother-language" disabled={languagesQuery.isPending} value={value.motherLanguageId ?? ''} onChange={e => onChange({ ...value, motherLanguageId: e.target.value ? Number(e.target.value) : null })} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"><option value="">{languagesQuery.isPending ? 'Loading…' : 'Select…'}</option>{(languagesQuery.data ?? []).map((option: { id:number; label?:string; name?:string; languageName?:string }) => <option key={option.id} value={option.id}>{option.label ?? option.name ?? option.languageName}</option>)}</select>{languagesQuery.isError && <p role="alert" className="mt-1 text-xs text-red-600">Mother Language options could not be loaded.</p>}</div>
        <div><label className="mb-1 block text-xs font-medium text-slate-600">Height (feet and inches)</label><div className="flex gap-2"><input required id="onboarding-height-feet" aria-label="Height feet" type="number" min="0" value={value.heightFeet ?? ''} onChange={e => onChange({ ...value, heightFeet: e.target.value === '' ? null : Number(e.target.value) })} placeholder="Feet" className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" /><input required id="onboarding-height-inches" aria-label="Height inches" type="number" min="0" max="11" value={value.heightInches ?? ''} onChange={e => onChange({ ...value, heightInches: e.target.value === '' ? null : Number(e.target.value) })} placeholder="Inches (0–11)" className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" /></div></div>
        <div><label htmlFor="onboarding-personal-mark" className="mb-1 block text-xs font-medium text-slate-600">Personal Mark of Identification</label><input required id="onboarding-personal-mark" maxLength={255} value={value.personalMarkOfIdentification ?? ''} onChange={e => onChange({ ...value, personalMarkOfIdentification: e.target.value || null })} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" /></div>
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Social Category</label>
          <select
            required
            value={socialProfile.socialCategory}
            onChange={(e) => onSocialProfileChange({ ...socialProfile, socialCategory: e.target.value as SocialCategory })}
            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          >
            <option value="GEN">General</option>
            <option value="SC">SC</option>
            <option value="ST">ST</option>
            <option value="OBC_NCL">OBC (Non-Creamy Layer)</option>
            <option value="OTHER">Other</option>
          </select>
        </div>
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Sub-Caste / Community</label>
          <input
            value={socialProfile.subCasteCommunity}
            onChange={(e) => onSocialProfileChange({ ...socialProfile, subCasteCommunity: e.target.value })}
            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          />
        </div>
        {/* EWS / Ex-Servicemen: employee-level Personal Details
            attributes (PIMS Personal Particulars Phase 2) - relocated here
            from the Family & Nominee step (Step7Family), which was only a
            UI/domain-boundary defect; the underlying employee_social_profiles
            columns were already employee-level and did not move. */}
        <label className="flex items-center gap-2 text-sm text-slate-700">
          <input
            type="checkbox"
            checked={socialProfile.isExServiceman}
            onChange={(e) => onSocialProfileChange({ ...socialProfile, isExServiceman: e.target.checked })}
          />
          Ex-Serviceman
        </label>
        <label className="flex items-center gap-2 text-sm text-slate-700">
          <input
            type="checkbox"
            checked={socialProfile.isEws}
            onChange={(e) => onSocialProfileChange({ ...socialProfile, isEws: e.target.checked })}
          />
          Economically Weaker Section (EWS)
        </label>
        <label className="flex items-center gap-2 text-sm text-slate-700">
          <input
            type="checkbox"
            checked={socialProfile.isPwbd}
            onChange={(e) =>
              onSocialProfileChange({
                ...socialProfile,
                isPwbd: e.target.checked,
                // DIS23/24 applied client-side too - unchecking Disability
                // always clears type/band/UDID in the same change.
                disabilityTypeId: e.target.checked ? socialProfile.disabilityTypeId : null,
                disabilityBand: e.target.checked ? socialProfile.disabilityBand : null,
                udid: e.target.checked ? socialProfile.udid : '',
              })
            }
          />
          Person with Benchmark Disability (PwBD)
        </label>
        {socialProfile.isPwbd && (
          <>
            <div>
              <label htmlFor="onboarding-disability-type" className="mb-1 block text-xs font-medium text-slate-600">Disability Type</label>
              <select
                id="onboarding-disability-type"
                required
                value={socialProfile.disabilityTypeId ?? ''}
                onChange={(e) =>
                  onSocialProfileChange({ ...socialProfile, disabilityTypeId: e.target.value ? Number(e.target.value) : null })
                }
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              >
                <option value="">Select...</option>
                {disabilityTypesQuery.data?.map((option) => (
                  <option key={option.id} value={option.id}>
                    {option.label}
                  </option>
                ))}
              </select>
            </div>
            <div>
              <label htmlFor="onboarding-disability-band" className="mb-1 block text-xs font-medium text-slate-600">Disability Percentage</label>
              <select
                id="onboarding-disability-band"
                required
                value={socialProfile.disabilityBand ?? ''}
                onChange={(e) => onSocialProfileChange({ ...socialProfile, disabilityBand: (e.target.value || null) as DisabilityBand | null })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              >
                <option value="">Select...</option>
                {DISABILITY_BAND_OPTIONS.map((o) => (
                  <option key={o.value} value={o.value}>
                    {o.label}
                  </option>
                ))}
              </select>
              <p className="mt-1 text-xs text-slate-400">Double TA eligibility is derived from this automatically ("40% and above" only).</p>
            </div>
            <div>
              <label htmlFor="onboarding-udid" className="mb-1 block text-xs font-medium text-slate-600">UDID (Unique Disability ID)</label>
              <input
                id="onboarding-udid"
                required
                maxLength={UDID_MAX_LENGTH}
                autoComplete="off"
                aria-invalid={showUdidError}
                value={socialProfile.udid}
                onChange={(e) => onSocialProfileChange({ ...socialProfile, udid: normaliseUdid(e.target.value) })}
                onBlur={() => setUdidTouched(true)}
                placeholder="AB1234567890123456"
                className={`w-full rounded-md border border-slate-300 px-3 py-2 text-sm uppercase ${errorInputClass(showUdidError)}`}
              />
              <FieldError message={showUdidError ? udidProblem : null} />
            </div>
          </>
        )}
      </div>
    </div>
    </div>
  )
}
