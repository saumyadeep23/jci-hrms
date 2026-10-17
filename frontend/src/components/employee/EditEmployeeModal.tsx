import { useEffect, useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { AlertTriangle } from 'lucide-react'
import { apiClient } from '../../api/client'
import { formatDate } from '../../lib/date'
import { useToast } from '../common/ToastProvider'
import { describeApiError, describeApiErrorList, getFieldErrors } from '../../lib/apiError'
import { useIfscLookup } from '../../hooks/useIfscLookup'
import { DatePicker } from '../common/DatePicker'
import { Modal } from '../common/Modal'
import { FormErrorBanner } from '../common/FormErrorBanner'
import { Badge, ErrorState, FieldError, LoadingState, PrimaryButton, errorInputClass } from '../common/ui'
import { PincodeAddressFields, EMPTY_ADDRESS, type AddressValue } from './PincodeAddressFields'
import { DocumentUploadField } from '../../pages/hr/onboarding/DocumentUploadField'
import { EmployeeVehicleAllotmentSection } from './EmployeeVehicleAllotmentSection'
import { EmployeeQualificationsPanel } from './EmployeeQualificationsPanel'
import { EmployeePastServicePanel } from './EmployeePastServicePanel'
import { EmployeeFamilyNomineesPanel } from './EmployeeFamilyNomineesPanel'
import { EmployeeQuarterAllotmentsPanel } from './EmployeeQuarterAllotmentsPanel'
import {
  BLOOD_GROUP_OPTIONS,
  BLOOD_GROUP_PLACEHOLDER,
  DISABILITY_BAND_OPTIONS,
  GENDER_OPTIONS,
  MARITAL_STATUS_OPTIONS,
  UDID_MAX_LENGTH,
  normalisePersonName,
  normaliseUdid,
  udidError,
  validatePersonNames,
} from '../../lib/employeeOptions'
import type {
  BloodGroup,
  DesignationResponse,
  DisabilityBand,
  DisabilityPercentageBand,
  DisabilityTypeOption,
  EmployeeAddressRequest,
  EmployeeAddressResponse,
  EmployeeBankAccountRequest,
  EmployeeBankAccountResponse,
  EmployeeRequest,
  EmployeeResponse,
  EmployeeStatus,
  Gender,
  LanguageOption,
  MaritalStatus,
  Page,
  ReligionOption,
  Salutation,
  SocialCategory,
  SocialProfileRequest,
  SocialProfileResponse,
} from '../../types/api'

/** Display-only labels for the 5 approved bands (mirrors DisabilityPercentageBand.getLabel() server-side) - the bands themselves are a fixed, backend-validated 5-value set, not master data a frontend/backend pair could drift on. */
const DISABILITY_BAND_LABELS: Record<DisabilityPercentageBand, string> = {
  PCT_40_49: '40% - 49%',
  PCT_50_59: '50% - 59%',
  PCT_60_69: '60% - 69%',
  PCT_70_79: '70% - 79%',
  PCT_80_PLUS: '80% and above',
}

const TABS = [
  'Personal Details',
  'Employment & Post',
  'Contact',
  'Bank Account',
  'Address',
  'Qualifications',
  'Past Service',
  'Family & Nominees',
  'Company Accommodation',
] as const
type Tab = (typeof TABS)[number]

const PLACEHOLDER_PHONE_PATTERN = /^9{10}$|^900000/

function isoToLocalDate(iso: string): Date | null {
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(iso)
  if (!m) return null
  return new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]))
}

function toIso(date: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

function lastDayRuleAnniversary(dob: Date, age: number): Date {
  const targetYear = dob.getFullYear() + age
  return dob.getDate() === 1 ? new Date(targetYear, dob.getMonth(), 0) : new Date(targetYear, dob.getMonth() + 1, 0)
}

function directorTermEnd(doj: Date): Date {
  const d = new Date(doj.getFullYear() + 5, doj.getMonth(), doj.getDate())
  d.setDate(d.getDate() - 1)
  return d
}

interface SuperannuationPreview { date: string; isDirector: boolean }

function calculateSuperannuation(dobIso: string, dojIso: string, designationId: string, designations: DesignationResponse[]): SuperannuationPreview | null {
  const dob = isoToLocalDate(dobIso)
  if (!dob) return null
  const designation = designations.find((d) => String(d.id) === designationId)
  const isDirector = designation?.categoryType === 'Director' || designation?.cadre === 'BOARD'
  const ageBasedDate = lastDayRuleAnniversary(dob, isDirector ? 60 : 58)
  if (!isDirector) return { date: toIso(ageBasedDate), isDirector: false }
  const doj = dojIso ? isoToLocalDate(dojIso) : null
  if (!doj) return { date: toIso(ageBasedDate), isDirector: true }
  const termEndDate = directorTermEnd(doj)
  return { date: toIso(termEndDate < ageBasedDate ? termEndDate : ageBasedDate), isDirector: true }
}

type EmployeeForm = {
  salutation: Salutation
  firstName: string
  middleName: string
  lastName: string
  gender: Gender
  dateOfBirth: string
  maritalStatus: MaritalStatus
  bloodGroup: BloodGroup | ''
  nationality: string
  motherTongue: string
  panNumber: string
  cpfAcNo: string
  uanNo: string
  aadhaarNumber: string
  personalEmail: string
  officialEmail: string
  phone: string
  officialMobile: string
  dateOfJoining: string
  departmentId: string
  designationId: string
  roId: string
  dpcId: string
  status: EmployeeStatus
  geofenceExempted: boolean
  /** Sanctioned Post (post_master) - '' means no post assignment. Selecting one auto-syncs departmentId/designationId/roId to the post's own values. */
  postId: string
  isNpsEligible: boolean
  isEpsEligible: boolean
  isEpsHigherPensionEligible: boolean
  pranNumber: string
  religionId: string
  motherLanguageId: string
  heightFeet: string
  heightInches: string
  serviceBookNumber: string
  personalMarkOfIdentification: string
}

type BankForm = {
  bankName: string
  bankBranch: string
  bankAccountNumber: string
  reenterBankAccountNumber: string
  bankIfsc: string
  cancelledChequeS3Key: string | null
}

const EMPTY_BANK_FORM: BankForm = {
  bankName: '',
  bankBranch: '',
  bankAccountNumber: '',
  reenterBankAccountNumber: '',
  bankIfsc: '',
  cancelledChequeS3Key: null,
}

function employeeFormFrom(employee: EmployeeResponse): EmployeeForm {
  return {
    salutation: employee.salutation,
    firstName: employee.firstName,
    middleName: employee.middleName ?? '',
    lastName: employee.lastName ?? '',
    gender: employee.gender,
    dateOfBirth: employee.dateOfBirth,
    maritalStatus: employee.maritalStatus,
    bloodGroup: employee.bloodGroup ?? '',
    nationality: employee.nationality,
    motherTongue: employee.motherTongue ?? '',
    panNumber: employee.panNumber,
    cpfAcNo: employee.cpfAcNo ?? '',
    uanNo: employee.uanNo ?? '',
    aadhaarNumber: '',
    personalEmail: employee.personalEmail,
    officialEmail: employee.officialEmail ?? '',
    phone: employee.phone,
    officialMobile: employee.officialMobile ?? '',
    dateOfJoining: employee.dateOfJoining,
    departmentId: String(employee.departmentId),
    designationId: String(employee.designationId),
    roId: employee.roId != null ? String(employee.roId) : '',
    dpcId: employee.dpcId != null ? String(employee.dpcId) : '',
    status: employee.status,
    geofenceExempted: employee.geofenceExempted,
    postId: employee.postId != null ? String(employee.postId) : '',
    isNpsEligible: employee.isNpsEligible,
    isEpsEligible: employee.isEpsEligible,
    isEpsHigherPensionEligible: employee.isEpsHigherPensionEligible,
    pranNumber: employee.pranNumber ?? '',
    religionId: employee.religionId != null ? String(employee.religionId) : '',
    motherLanguageId: employee.motherLanguageId != null ? String(employee.motherLanguageId) : '',
    heightFeet: employee.heightFeet != null ? String(employee.heightFeet) : '',
    heightInches: employee.heightInches != null ? String(employee.heightInches) : '',
    serviceBookNumber: employee.serviceBookNumber != null ? String(employee.serviceBookNumber) : '',
    personalMarkOfIdentification: employee.personalMarkOfIdentification ?? '',
  }
}

function bankFormFrom(account: EmployeeBankAccountResponse | null): BankForm {
  if (!account) return EMPTY_BANK_FORM
  return {
    bankName: account.bankName,
    bankBranch: account.bankBranch,
    bankAccountNumber: account.bankAccountNumber,
    reenterBankAccountNumber: account.bankAccountNumber,
    bankIfsc: account.bankIfsc,
    cancelledChequeS3Key: null,
  }
}

function addressValueFrom(address: EmployeeAddressResponse | undefined): AddressValue {
  if (!address) return EMPTY_ADDRESS
  return {
    addressLine: address.addressLine1,
    addressLine2: address.addressLine2 ?? '',
    policeStation: address.policeStation ?? '',
    city: address.city,
    state: address.state,
    district: address.district,
    pinCode: address.pinCode,
  }
}

/** Wrapper that loads everything the tabbed form needs (employee, addresses, bank accounts, department/designation/RO/DPC option lists) before rendering the form - keeps every tab's initial state built from one consistent snapshot, so switching tabs never re-fetches or resets what's already been typed. */
export function EditEmployeeModal({ employeeId, onClose }: { employeeId: number; onClose: () => void }) {
  const employeeQuery = useQuery({
    queryKey: ['employee', employeeId],
    queryFn: async () => (await apiClient.get<EmployeeResponse>(`/employees/${employeeId}`)).data,
  })
  const addressesQuery = useQuery({
    queryKey: ['employee-addresses', employeeId],
    queryFn: async () => (await apiClient.get<EmployeeAddressResponse[]>(`/v1/employees/${employeeId}/addresses`)).data,
  })
  const bankAccountsQuery = useQuery({
    queryKey: ['employee-bank-accounts', employeeId],
    queryFn: async () => (await apiClient.get<EmployeeBankAccountResponse[]>(`/v1/employees/${employeeId}/bank-accounts`)).data,
  })

  const isLoading = employeeQuery.isLoading || addressesQuery.isLoading || bankAccountsQuery.isLoading
  const isError = employeeQuery.isError || addressesQuery.isError || bankAccountsQuery.isError

  if (isLoading || isError || !employeeQuery.data) {
    return (
      <Modal title="Edit Employee" onClose={onClose}>
        {isLoading && <LoadingState label="Loading employee..." />}
        {isError && <p className="text-sm text-rose-600">Could not load this employee's full record.</p>}
      </Modal>
    )
  }

  return (
    <EditEmployeeForm
      employee={employeeQuery.data}
      addresses={addressesQuery.data ?? []}
      bankAccounts={bankAccountsQuery.data ?? []}
      onClose={onClose}
    />
  )
}

function EditEmployeeForm({
  employee,
  addresses,
  bankAccounts,
  onClose,
}: {
  employee: EmployeeResponse
  addresses: EmployeeAddressResponse[]
  bankAccounts: EmployeeBankAccountResponse[]
  onClose: () => void
}) {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const [tab, setTab] = useState<Tab>('Personal Details')

  const presentAddress = addresses.find((a) => a.addressType === 'PRESENT')
  const permanentAddress = addresses.find((a) => a.addressType === 'PERMANENT')
  const primaryBankAccount = bankAccounts.find((a) => a.primaryDisbursal) ?? bankAccounts[0] ?? null

  const [form, setForm] = useState<EmployeeForm>(() => employeeFormFrom(employee))
  const [permanent, setPermanent] = useState<AddressValue>(() => addressValueFrom(permanentAddress))
  const [presentSameAsPermanent, setPresentSameAsPermanent] = useState(
    () => Boolean(permanentAddress) && presentAddress?.addressLine1 === permanentAddress?.addressLine1 && presentAddress?.pinCode === permanentAddress?.pinCode,
  )
  const [present, setPresent] = useState<AddressValue>(() => addressValueFrom(presentAddress))
  const [bankForm, setBankForm] = useState<BankForm>(() => bankFormFrom(primaryBankAccount))
  const initialBankForm = useMemo(() => bankFormFrom(primaryBankAccount), [primaryBankAccount])

  const designationsQuery = useQuery({
    queryKey: ['designations-all'],
    queryFn: async () => (await apiClient.get<Page<DesignationResponse>>('/designations', { params: { size: 200 } })).data.content,
  })
  const socialProfileQuery = useQuery({
    queryKey: ['employee-social-profile', employee.id],
    queryFn: async () => {
      const res = await apiClient.get<SocialProfileResponse>(`/employees/${employee.id}/social-profile`, {
        validateStatus: (s) => s === 200 || s === 204,
      })
      return res.status === 200 ? res.data : null
    },
  })
  const [socialForm, setSocialForm] = useState<SocialProfileRequest>({
    socialCategory: 'GEN',
    subCasteCommunity: '',
    isPwbd: false,
    disabilityTypeId: null,
    disabilityBand: null,
    udid: '',
    isExServiceman: false,
    isEws: false,
  })
  useEffect(() => {
    if (socialProfileQuery.data) {
      setSocialForm({
        socialCategory: socialProfileQuery.data.socialCategory,
        subCasteCommunity: socialProfileQuery.data.subCasteCommunity ?? '',
        isPwbd: socialProfileQuery.data.isPwbd,
        disabilityTypeId: socialProfileQuery.data.disabilityTypeId ?? null,
        disabilityBand: socialProfileQuery.data.disabilityBand ?? null,
        udid: socialProfileQuery.data.udid ?? '',
        isExServiceman: socialProfileQuery.data.isExServiceman,
        isEws: socialProfileQuery.data.isEws,
      })
    }
  }, [socialProfileQuery.data])
  const socialProfileMutation = useMutation({
    // The certified percentage is no longer written from this form (V146) - the band is authoritative and the historical value is kept as recorded.
    mutationFn: async () =>
      apiClient.put(`/employees/${employee.id}/social-profile`, {
        ...socialForm,
        disabilityPercentage: null,
        disabilityBand: socialForm.isPwbd ? socialForm.disabilityBand : null,
        udid: socialForm.isPwbd ? normaliseUdid(socialForm.udid) || null : null,
      } satisfies SocialProfileRequest),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['employee-social-profile', employee.id] }),
  })
  const socialFieldErrors = getFieldErrors(socialProfileMutation.error)
  const udidFormatProblem = socialForm.isPwbd && socialForm.udid !== '' ? udidError(socialForm.udid, false) : null
  // Controlled Disability Type dropdown source (V127) - backend master is authoritative (Spec Section 83/89).
  const disabilityTypesQuery = useQuery({
    queryKey: ['master', 'disability-types'],
    queryFn: async () => (await apiClient.get<DisabilityTypeOption[]>('/v1/master/disability-types')).data,
  })
  // HR-approved suggested replacement for a retired legacy type - shown only, never applied automatically.
  const suggestedCode = socialProfileQuery.data?.suggestedDisabilityTypeCode
  const suggestedType = suggestedCode ? disabilityTypesQuery.data?.find((o) => o.code === suggestedCode) : undefined
  // Controlled Religion/Mother Language dropdown sources (V126) - never hard-coded in React (Spec Section 71/11).
  const religionsQuery = useQuery({
    queryKey: ['master', 'religions'],
    queryFn: async () => (await apiClient.get<ReligionOption[]>('/v1/master/religions')).data,
  })
  const languagesQuery = useQuery({
    queryKey: ['master', 'languages'],
    queryFn: async () => (await apiClient.get<LanguageOption[]>('/v1/master/languages')).data,
  })
  // Preview only (Spec Section 76) - backend derivation on save is authoritative.
  const previewedMinorityClassification = useMemo(
    () => religionsQuery.data?.find((r) => String(r.id) === form.religionId)?.minorityClassification ?? null,
    [religionsQuery.data, form.religionId],
  )

  const superannuationPreview = useMemo(
    () => calculateSuperannuation(form.dateOfBirth, form.dateOfJoining, form.designationId, designationsQuery.data ?? []),
    [form.dateOfBirth, form.dateOfJoining, form.designationId, designationsQuery.data],
  )

  const isPlaceholderPhone = PLACEHOLDER_PHONE_PATTERN.test(form.phone)
  const isMissingOfficialEmail = form.officialEmail.trim() === ''

  const { isFetching: isIfscFetching, error: ifscError, setDebouncedIfsc } = useIfscLookup(bankForm.bankIfsc, (bankName, branch) => {
    setBankForm((prev) => ({ ...prev, bankName: bankName ?? prev.bankName, bankBranch: branch ?? prev.bankBranch }))
  })

  const bankFormDirty =
    bankForm.bankName !== initialBankForm.bankName ||
    bankForm.bankBranch !== initialBankForm.bankBranch ||
    bankForm.bankAccountNumber !== initialBankForm.bankAccountNumber ||
    bankForm.bankIfsc !== initialBankForm.bankIfsc

  const updateMutation = useMutation({
    mutationFn: async (saveTab: 'Personal Details' | 'Contact' | 'Address' | 'Bank Account') => {
      // The update API is a complete-record request. Start from the last saved employee record
      // and overlay only the fields belonging to the active tab, so unsaved edits on another tab
      // can never be submitted accidentally.
      const saved = employeeFormFrom(employee)
      const source: EmployeeForm = saveTab === 'Personal Details'
        ? { ...saved, ...form, personalEmail: saved.personalEmail, officialEmail: saved.officialEmail, phone: saved.phone, officialMobile: saved.officialMobile }
        : { ...saved, personalEmail: form.personalEmail, officialEmail: form.officialEmail, phone: form.phone, officialMobile: form.officialMobile }
      const employeePayload: EmployeeRequest = {
        salutation: source.salutation, firstName: normalisePersonName(source.firstName), middleName: normalisePersonName(source.middleName) || null,
        lastName: normalisePersonName(source.lastName) || null, gender: source.gender, dateOfBirth: source.dateOfBirth,
        maritalStatus: source.maritalStatus, bloodGroup: source.bloodGroup || null, nationality: source.nationality,
        motherTongue: source.motherTongue || null, panNumber: source.panNumber, cpfAcNo: source.cpfAcNo,
        uanNo: source.uanNo || null, aadhaarNumber: source.aadhaarNumber || null, personalEmail: source.personalEmail,
        officialEmail: source.officialEmail || null, phone: source.phone, officialMobile: source.officialMobile || null,
        dateOfJoining: source.dateOfJoining, departmentId: Number(source.departmentId), designationId: Number(source.designationId),
        roId: source.roId ? Number(source.roId) : null, dpcId: source.dpcId ? Number(source.dpcId) : null,
        status: source.status, geofenceExempted: source.geofenceExempted, postId: null,
        isNpsEligible: source.isNpsEligible, isEpsEligible: source.isEpsEligible,
        isEpsHigherPensionEligible: source.isEpsEligible ? source.isEpsHigherPensionEligible : false, pranNumber: source.pranNumber || null,
        religionId: source.religionId ? Number(source.religionId) : null, motherLanguageId: source.motherLanguageId ? Number(source.motherLanguageId) : null,
        heightFeet: source.heightFeet ? Number(source.heightFeet) : null, heightInches: source.heightInches ? Number(source.heightInches) : null,
        serviceBookNumber: source.serviceBookNumber ? Number(source.serviceBookNumber) : null,
        personalMarkOfIdentification: source.personalMarkOfIdentification || null,
      }

      const finalPresent = presentSameAsPermanent ? permanent : present
      const permanentPayload: EmployeeAddressRequest = {
        addressType: 'PERMANENT',
        addressLine1: permanent.addressLine,
        addressLine2: permanent.addressLine2 || null,
        policeStation: permanent.policeStation || null,
        city: permanent.city,
        district: permanent.district,
        state: permanent.state,
        pinCode: permanent.pinCode,
      }
      const presentPayload: EmployeeAddressRequest = {
        addressType: 'PRESENT',
        addressLine1: finalPresent.addressLine,
        addressLine2: finalPresent.addressLine2 || null,
        policeStation: finalPresent.policeStation || null,
        city: finalPresent.city,
        district: finalPresent.district,
        state: finalPresent.state,
        pinCode: finalPresent.pinCode,
      }

      if (saveTab === 'Personal Details' || saveTab === 'Contact') {
        await apiClient.put(`/employees/${employee.id}`, employeePayload)
      } else if (saveTab === 'Address') {
        await Promise.all([
          apiClient.put(`/v1/employees/${employee.id}/addresses`, permanentPayload),
          apiClient.put(`/v1/employees/${employee.id}/addresses`, presentPayload),
        ])
      } else if (bankFormDirty) {
        await apiClient.post(`/v1/employees/${employee.id}/bank-accounts`, {
              bankName: bankForm.bankName,
              bankBranch: bankForm.bankBranch,
              bankAccountNumber: bankForm.bankAccountNumber,
              reenterBankAccountNumber: bankForm.reenterBankAccountNumber,
              bankIfsc: bankForm.bankIfsc,
              cancelledChequeS3Key: bankForm.cancelledChequeS3Key,
            } satisfies EmployeeBankAccountRequest)
      }
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['employees'] })
      queryClient.invalidateQueries({ queryKey: ['employee', employee.id] })
      queryClient.invalidateQueries({ queryKey: ['employee-360', employee.id] })
      queryClient.invalidateQueries({ queryKey: ['employee-addresses', employee.id] })
      queryClient.invalidateQueries({ queryKey: ['employee-bank-accounts', employee.id] })
      show({ tone: 'success', message: 'Changes saved for this tab.' })
    },
  })
  const fieldErrors = getFieldErrors(updateMutation.error)

  const bankMismatch = bankFormDirty && bankForm.bankAccountNumber !== bankForm.reenterBankAccountNumber

  // Same rules as Onboarding and the server, applied strictly only to the name parts changed in this edit, so an existing legacy name
  // (e.g. one with a hyphen) never blocks an unrelated change. Middle/last name are optional.
  const nameErrors = validatePersonNames(form, {
    firstName: employee.firstName,
    middleName: employee.middleName,
    lastName: employee.lastName,
  })
  const firstNameError = nameErrors.firstName ?? fieldErrors?.firstName ?? null
  const middleNameError = nameErrors.middleName ?? fieldErrors?.middleName ?? null
  const lastNameError = nameErrors.lastName ?? fieldErrors?.lastName ?? null

  const saveableTab = tab === 'Personal Details' || tab === 'Contact' || tab === 'Address' || tab === 'Bank Account'
  const formValid =
    (tab === 'Personal Details'
      ? form.firstName.trim() !== '' && nameErrors.firstName === null && nameErrors.middleName === null && nameErrors.lastName === null &&
        form.dateOfBirth !== '' && form.panNumber.trim() !== '' && form.cpfAcNo.trim() !== ''
      : tab === 'Contact'
        ? form.personalEmail.trim() !== '' && form.phone.trim().length === 10
        : tab === 'Bank Account'
          ? !bankMismatch
          : true)

  return (
    <Modal title={`Edit ${employee.fullName}`} onClose={onClose} maxWidthClassName="max-w-4xl">
      <form
        onSubmit={(e) => {
          e.preventDefault()
          if (saveableTab) updateMutation.mutate(tab)
        }}
      >
        {updateMutation.isError && (
          <FormErrorBanner title="Could not save" errors={describeApiErrorList(updateMutation.error, 'Could not save.')} />
        )}

        <div className="mb-4 flex flex-wrap gap-2 border-b border-slate-100 pb-3">
          {TABS.map((t) => (
            <button
              key={t}
              type="button"
              onClick={() => setTab(t)}
              className={`rounded-full px-3 py-1 text-xs font-medium transition-colors ${
                tab === t ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600'
              }`}
            >
              {t}
            </button>
          ))}
        </div>

        {tab === 'Personal Details' && (
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Salutation</label>
              <select
                value={form.salutation}
                onChange={(e) => setForm({ ...form, salutation: e.target.value as Salutation })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              >
                <option value="MR">Mr</option>
                <option value="MS">Ms</option>
                <option value="MRS">Mrs</option>
                <option value="DR">Dr</option>
              </select>
            </div>
            <div />
            <div>
              <label htmlFor="edit-first-name" className="mb-1 block text-xs font-medium text-slate-600">First Name</label>
              <input
                id="edit-first-name"
                required
                aria-invalid={firstNameError !== null}
                value={form.firstName}
                onChange={(e) => setForm({ ...form, firstName: e.target.value })}
                className={`w-full rounded-md border border-slate-300 px-3 py-2 text-sm ${errorInputClass(firstNameError !== null)}`}
              />
              <FieldError message={firstNameError} />
            </div>
            <div>
              <label htmlFor="edit-middle-name" className="mb-1 block text-xs font-medium text-slate-600">Middle Name (optional)</label>
              <input
                id="edit-middle-name"
                aria-invalid={middleNameError !== null}
                value={form.middleName}
                onChange={(e) => setForm({ ...form, middleName: e.target.value })}
                className={`w-full rounded-md border border-slate-300 px-3 py-2 text-sm ${errorInputClass(middleNameError !== null)}`}
              />
              <FieldError message={middleNameError} />
            </div>
            <div>
              <label htmlFor="edit-last-name" className="mb-1 block text-xs font-medium text-slate-600">Last Name (optional)</label>
              <input
                id="edit-last-name"
                aria-invalid={lastNameError !== null}
                value={form.lastName}
                onChange={(e) => setForm({ ...form, lastName: e.target.value })}
                className={`w-full rounded-md border border-slate-300 px-3 py-2 text-sm ${errorInputClass(lastNameError !== null)}`}
              />
              <FieldError message={lastNameError} />
            </div>
            <div>
              <label htmlFor="edit-gender" className="mb-1 block text-xs font-medium text-slate-600">Gender</label>
              <select
                id="edit-gender"
                value={form.gender}
                onChange={(e) => setForm({ ...form, gender: e.target.value as Gender })}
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
              <label htmlFor="edit-marital-status" className="mb-1 block text-xs font-medium text-slate-600">Marital Status</label>
              <select
                id="edit-marital-status"
                value={form.maritalStatus}
                onChange={(e) => setForm({ ...form, maritalStatus: e.target.value as MaritalStatus })}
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
              <label htmlFor="edit-blood-group" className="mb-1 block text-xs font-medium text-slate-600">Blood Group</label>
              <select
                id="edit-blood-group"
                value={form.bloodGroup}
                onChange={(e) => setForm({ ...form, bloodGroup: (e.target.value || '') as BloodGroup | '' })}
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
                value={form.nationality}
                onChange={(e) => setForm({ ...form, nationality: e.target.value })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            </div>

            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Date of Birth</label>
              <DatePicker value={form.dateOfBirth} onChange={(v) => setForm({ ...form, dateOfBirth: v })} hasError={Boolean(fieldErrors?.dateOfBirth)} />
              <FieldError message={fieldErrors?.dateOfBirth} />
              {superannuationPreview && (
                <Badge tone={superannuationPreview.isDirector ? 'warning' : 'brand'} className="mt-1.5 inline-block">
                  {superannuationPreview.isDirector
                    ? `Tenure / Superannuation: ${formatDate(superannuationPreview.date)} (5-Year Term / Age 60 Cap)`
                    : `Projected Superannuation: ${formatDate(superannuationPreview.date)} (Age 58 Rule)`}
                </Badge>
              )}
            </div>
            <div />

            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">PAN Number</label>
              <input
                required
                maxLength={10}
                value={form.panNumber}
                onChange={(e) => setForm({ ...form, panNumber: e.target.value.toUpperCase() })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm uppercase"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">CPF A/C No.</label>
              <input
                required
                maxLength={20}
                value={form.cpfAcNo}
                onChange={(e) => setForm({ ...form, cpfAcNo: e.target.value })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">UAN (Universal Account Number)</label>
              <input
                value={form.uanNo}
                inputMode="numeric"
                maxLength={12}
                placeholder="e.g. 101234567890"
                onChange={(e) => setForm({ ...form, uanNo: e.target.value.replace(/\D/g, '').slice(0, 12) })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Aadhaar Reference Number</label>
              <input
                value={form.aadhaarNumber}
                inputMode="numeric"
                maxLength={12}
                placeholder={employee.aadhaarRefNumber ?? 'Not on record'}
                onChange={(e) => setForm({ ...form, aadhaarNumber: e.target.value.replace(/\D/g, '').slice(0, 12) })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
              <p className="mt-1 text-[11px] text-slate-400">
                On record: {employee.aadhaarRefNumber ?? 'none'}. Enter a new 12-digit Aadhaar only to replace it.
              </p>
            </div>
            {form.motherTongue && !form.motherLanguageId && (
            <div>
              {/* Legacy free-text value (V27) - reference only, never a competing editable SSOT
                  alongside the controlled Mother Language dropdown below (Spec Section 12/ML10). */}
              <label className="mb-1 block text-xs font-medium text-slate-600">Legacy Mother Tongue (reference only)</label>
              <input
                readOnly
                value={form.motherTongue}
                placeholder="Not recorded"
                className="w-full rounded-md border border-slate-200 bg-slate-50 px-3 py-2 text-sm text-slate-500"
              />
            </div>
            )}

            <div className="col-span-2 mt-2 rounded-md border border-slate-200 p-3">
              <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">Religion, Mother Language &amp; Bio-Data</p>
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="mb-1 block text-xs font-medium text-slate-600">Religion</label>
                  <select
                    value={form.religionId}
                    onChange={(e) => setForm({ ...form, religionId: e.target.value })}
                    className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                  >
                    <option value="">Select...</option>
                    {religionsQuery.data?.map((option) => (
                      <option key={option.id} value={option.id}>
                        {option.label}
                      </option>
                    ))}
                  </select>
                </div>
                <div>
                  <label className="mb-1 block text-xs font-medium text-slate-600">National Minority Classification</label>
                  <input
                    readOnly
                    value={previewedMinorityClassification ? previewedMinorityClassification.replaceAll('_', ' ') : ''}
                    placeholder="Select a Religion"
                    className="w-full rounded-md border border-slate-200 bg-slate-50 px-3 py-2 text-sm text-slate-500"
                  />
                  <p className="mt-1 text-[11px] text-slate-400">Derived from Religion - not independently editable.</p>
                </div>
                <div>
                  <label className="mb-1 block text-xs font-medium text-slate-600">Mother Language</label>
                  <select
                    value={form.motherLanguageId}
                    onChange={(e) => setForm({ ...form, motherLanguageId: e.target.value })}
                    className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                  >
                    <option value="">Select...</option>
                    {languagesQuery.data?.map((option) => (
                      <option key={option.id} value={option.id}>
                        {option.label}
                      </option>
                    ))}
                  </select>
                </div>
                <div>
                  <label className="mb-1 block text-xs font-medium text-slate-600">Service Book Number</label>
                  <input
                    type="number"
                    value={form.serviceBookNumber}
                    onChange={(e) => setForm({ ...form, serviceBookNumber: e.target.value })}
                    className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs font-medium text-slate-600">Height</label>
                  <div className="flex gap-2">
                    <input
                      type="number"
                      min="0"
                      placeholder="Feet"
                      value={form.heightFeet}
                      onChange={(e) => setForm({ ...form, heightFeet: e.target.value })}
                      className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                    />
                    <input
                      type="number"
                      min="0"
                      max="11"
                      placeholder="Inches"
                      value={form.heightInches}
                      onChange={(e) => setForm({ ...form, heightInches: e.target.value })}
                      className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                    />
                  </div>
                </div>
                <div>
                  <label className="mb-1 block text-xs font-medium text-slate-600">Personal Mark of Identification</label>
                  <input
                    value={form.personalMarkOfIdentification}
                    onChange={(e) => setForm({ ...form, personalMarkOfIdentification: e.target.value })}
                    className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                  />
                </div>
              </div>
            </div>

            <div className="col-span-2 mt-2 rounded-md border border-slate-200 p-3">
              <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">Social Category / Reservation</p>
              {socialProfileQuery.isLoading ? (
                <LoadingState label="Loading..." />
              ) : (
                <>
                  <div className="grid grid-cols-2 gap-3">
                    <div>
                      <label className="mb-1 block text-xs font-medium text-slate-600">Social Category</label>
                      <select
                        value={socialForm.socialCategory}
                        onChange={(e) => setSocialForm({ ...socialForm, socialCategory: e.target.value as SocialCategory })}
                        className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                      >
                        {(['GEN', 'SC', 'ST', 'OBC_NCL', 'OTHER'] as SocialCategory[]).map((c) => (
                          <option key={c} value={c}>
                            {c.replace('_', '-')}
                          </option>
                        ))}
                      </select>
                    </div>
                    <div>
                      <label className="mb-1 block text-xs font-medium text-slate-600">Sub-Caste / Community</label>
                      <input
                        value={socialForm.subCasteCommunity ?? ''}
                        onChange={(e) => setSocialForm({ ...socialForm, subCasteCommunity: e.target.value })}
                        className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                      />
                    </div>
                    {/* EWS / Ex-Servicemen: employee-level Personal Details
                        & Bio-Data attributes (PIMS Personal Particulars
                        Phase 2) - never Family & Nominee (Spec Section
                        75-78). HR retains direct edit here per Spec Section
                        79-80/91; an employee only ever reaches these three
                        fields through the ESS change-request flow, not this
                        modal. */}
                    <label className="flex items-center gap-2 text-sm text-slate-700">
                      <input
                        type="checkbox"
                        checked={socialForm.isExServiceman}
                        onChange={(e) => setSocialForm({ ...socialForm, isExServiceman: e.target.checked })}
                      />
                      Ex-Serviceman
                    </label>
                    <label className="flex items-center gap-2 text-sm text-slate-700">
                      <input
                        type="checkbox"
                        checked={socialForm.isEws}
                        onChange={(e) => setSocialForm({ ...socialForm, isEws: e.target.checked })}
                      />
                      Economically Weaker Section (EWS)
                    </label>
                    <label className="flex items-center gap-2 text-sm text-slate-700">
                      <input
                        type="checkbox"
                        checked={socialForm.isPwbd}
                        onChange={(e) =>
                          setSocialForm({
                            ...socialForm,
                            isPwbd: e.target.checked,
                            // DIS23/24 client-side too - unchecking Disability clears type/band/UDID in the same change.
                            disabilityTypeId: e.target.checked ? socialForm.disabilityTypeId : null,
                            disabilityBand: e.target.checked ? socialForm.disabilityBand : null,
                            udid: e.target.checked ? socialForm.udid : '',
                          })
                        }
                      />
                      Person with Benchmark Disability (PwBD)
                    </label>
                    <div />
                    {socialForm.isPwbd && (
                      <>
                        <div>
                          <label htmlFor="edit-disability-type" className="mb-1 block text-xs font-medium text-slate-600">Disability Type</label>
                          <select
                            id="edit-disability-type"
                            aria-invalid={Boolean(socialFieldErrors?.disabilityTypeId)}
                            value={socialForm.disabilityTypeId ?? ''}
                            onChange={(e) =>
                              setSocialForm({ ...socialForm, disabilityTypeId: e.target.value ? Number(e.target.value) : null })
                            }
                            className={`w-full rounded-md border border-slate-300 px-3 py-2 text-sm ${errorInputClass(Boolean(socialFieldErrors?.disabilityTypeId))}`}
                          >
                            <option value="">Select...</option>
                            {disabilityTypesQuery.data?.map((option) => (
                              <option key={option.id} value={option.id}>
                                {option.label}
                              </option>
                            ))}
                            {/* A retired legacy type stays visible (never blanked); HR replaces it deliberately. */}
                            {socialProfileQuery.data?.disabilityTypeActive === false &&
                              socialProfileQuery.data.disabilityTypeId != null &&
                              !disabilityTypesQuery.data?.some((o) => o.id === socialProfileQuery.data?.disabilityTypeId) && (
                                <option value={socialProfileQuery.data.disabilityTypeId}>
                                  {socialProfileQuery.data.disabilityTypeLabel ?? 'Existing type'} (retired - HR review)
                                </option>
                              )}
                          </select>
                          <FieldError message={socialFieldErrors?.disabilityTypeId} />
                          {socialProfileQuery.data?.disabilityTypeActive === false && (
                            <p role="status" className="mt-1 text-xs text-amber-700">
                              This disability type has been retired.
                              {suggestedType
                                ? ` Suggested replacement: ${suggestedType.label} - not applied automatically; select it to confirm.`
                                : ' HR review needed to choose a current type.'}
                            </p>
                          )}
                        </div>
                        <div>
                          <label htmlFor="edit-disability-band" className="mb-1 block text-xs font-medium text-slate-600">Disability Percentage</label>
                          <select
                            id="edit-disability-band"
                            aria-invalid={Boolean(socialFieldErrors?.disabilityBand)}
                            value={socialForm.disabilityBand ?? ''}
                            onChange={(e) => setSocialForm({ ...socialForm, disabilityBand: (e.target.value || null) as DisabilityBand | null })}
                            className={`w-full rounded-md border border-slate-300 px-3 py-2 text-sm ${errorInputClass(Boolean(socialFieldErrors?.disabilityBand))}`}
                          >
                            <option value="">Select...</option>
                            {DISABILITY_BAND_OPTIONS.map((o) => (
                              <option key={o.value} value={o.value}>
                                {o.label}
                              </option>
                            ))}
                          </select>
                          <FieldError message={socialFieldErrors?.disabilityBand} />
                          <p className="mt-1 text-xs text-slate-400">
                            Double TA eligibility:{' '}
                            {socialForm.disabilityBand === 'AT_LEAST_40' ? 'eligible' : socialForm.disabilityBand === 'BELOW_40' ? 'not eligible' : 'not yet determined'}{' '}
                            (derived from this band by the server).
                          </p>
                          {socialProfileQuery.data?.disabilityPercentage != null && (
                            <p className="mt-1 text-xs text-slate-400">
                              Historical certified percentage on record: {socialProfileQuery.data.disabilityPercentage}%
                              {socialProfileQuery.data.disabilityPercentageBand
                                ? ` (${DISABILITY_BAND_LABELS[socialProfileQuery.data.disabilityPercentageBand]})`
                                : ''}{' '}
                              - kept for reference, no longer edited here.
                            </p>
                          )}
                          {socialProfileQuery.data?.legacyPercentageConflict && (
                            <p role="status" className="mt-1 text-xs text-amber-700">
                              The band on record disagrees with the historical certified percentage - HR to verify against the certificate.
                            </p>
                          )}
                        </div>
                        <div>
                          <label htmlFor="edit-udid" className="mb-1 block text-xs font-medium text-slate-600">UDID (Unique Disability ID)</label>
                          <input
                            id="edit-udid"
                            maxLength={UDID_MAX_LENGTH}
                            autoComplete="off"
                            aria-invalid={Boolean(udidFormatProblem ?? socialFieldErrors?.udid)}
                            value={socialForm.udid ?? ''}
                            onChange={(e) => setSocialForm({ ...socialForm, udid: normaliseUdid(e.target.value) })}
                            placeholder="AB1234567890123456"
                            className={`w-full rounded-md border border-slate-300 px-3 py-2 text-sm uppercase ${errorInputClass(Boolean(udidFormatProblem ?? socialFieldErrors?.udid))}`}
                          />
                          <FieldError message={udidFormatProblem ?? socialFieldErrors?.udid} />
                          {socialProfileQuery.data?.udidMissing && !socialForm.udid && (
                            <p role="status" className="mt-1 text-xs text-amber-700">No UDID is recorded for this employee yet - please capture it from the disability certificate.</p>
                          )}
                        </div>
                      </>
                    )}
                  </div>
                  <div className="mt-2 flex justify-end">
                    <button
                      type="button"
                      disabled={socialProfileMutation.isPending}
                      onClick={() => socialProfileMutation.mutate()}
                      className="rounded-md bg-brand-forest px-3 py-1.5 text-xs font-medium text-white disabled:opacity-50"
                    >
                      Save Social Profile
                    </button>
                  </div>
                  {socialProfileMutation.isError && (
                    <ErrorState message={describeApiError(socialProfileMutation.error, 'Could not save the social profile.')} />
                  )}
                </>
              )}
            </div>
          </div>
        )}

        {tab === 'Employment & Post' && (
          <div className="space-y-4">
            <div className="rounded-md border border-amber-200 bg-amber-50 p-3 text-sm text-amber-900">
              Employment, posting, location and status are controlled through their dedicated workflow. They are shown here for reference only.
            </div>
            <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Employment Type</label>
              <p className="rounded-md border border-slate-200 bg-slate-50 px-3 py-2 text-sm text-slate-600">
                {employee.employmentCategory ?? 'Not set'}
              </p>
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Sanctioned Post</label>
              <p className="rounded-md border border-slate-200 bg-slate-50 px-3 py-2 text-sm text-slate-600">
                {employee.postCode ? `${employee.postCode} - ${employee.postTitle}` : 'No post assigned'}
              </p>
            </div>

            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Department</label>
              <p className="rounded-md border border-slate-200 bg-slate-50 px-3 py-2 text-sm text-slate-600">{employee.departmentName}</p>
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Designation</label>
              <p className="rounded-md border border-slate-200 bg-slate-50 px-3 py-2 text-sm text-slate-600">{employee.designationTitle}</p>
            </div>

            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Regional Office</label>
              <p className="rounded-md border border-slate-200 bg-slate-50 px-3 py-2 text-sm text-slate-600">{employee.roName ?? 'Not assigned'}</p>
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">DPC Unit</label>
              <p className="rounded-md border border-slate-200 bg-slate-50 px-3 py-2 text-sm text-slate-600">{employee.dpcName ?? 'Not assigned'}</p>
            </div>

            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Date of Joining</label>
              <p className="rounded-md border border-slate-200 bg-slate-50 px-3 py-2 text-sm text-slate-600">{formatDate(employee.dateOfJoining)}</p>
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Status</label>
              <p className="rounded-md border border-slate-200 bg-slate-50 px-3 py-2 text-sm text-slate-600">{employee.status}</p>
            </div>
            </div>
            <EmployeeVehicleAllotmentSection employeeId={employee.id} />
          </div>
        )}

        {tab === 'Contact' && (
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Personal Email</label>
              <input
                required
                type="email"
                value={form.personalEmail}
                onChange={(e) => setForm({ ...form, personalEmail: e.target.value })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Official Email</label>
              <input
                type="email"
                value={form.officialEmail}
                onChange={(e) => setForm({ ...form, officialEmail: e.target.value })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
              {isMissingOfficialEmail && (
                <p className="mt-1 flex items-center gap-1 text-[11px] text-amber-600">
                  <AlertTriangle size={12} /> Not yet assigned - update once the @jcimail.in account is provisioned.
                </p>
              )}
            </div>

            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Phone / Primary Mobile</label>
              <input
                required
                maxLength={10}
                value={form.phone}
                onChange={(e) => setForm({ ...form, phone: e.target.value.replace(/\D/g, '').slice(0, 10) })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
              {isPlaceholderPhone && (
                <p className="mt-1 flex items-center gap-1 text-[11px] text-amber-600">
                  <AlertTriangle size={12} /> Looks like a placeholder number - confirm with the employee and update.
                </p>
              )}
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Official Mobile</label>
              <input
                value={form.officialMobile}
                onChange={(e) => setForm({ ...form, officialMobile: e.target.value })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
          </div>
        )}

        {tab === 'Bank Account' && (
          <div className="grid grid-cols-2 gap-3">
            {!bankFormDirty && primaryBankAccount && (
              <p className="col-span-2 text-xs text-slate-400">
                Showing the current primary account. Changing any field below records it as a new primary account
                (the existing one is kept in history).
              </p>
            )}
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">IFSC Code</label>
              <input
                maxLength={11}
                value={bankForm.bankIfsc}
                onChange={(e) => setBankForm({ ...bankForm, bankIfsc: e.target.value.toUpperCase() })}
                onBlur={() => setDebouncedIfsc(bankForm.bankIfsc)}
                className={`w-full rounded-md border border-slate-300 px-3 py-2 text-sm uppercase ${errorInputClass(ifscError !== null)}`}
                placeholder="SBIN0001234"
              />
              {isIfscFetching && <p className="mt-1 text-[11px] text-slate-400">Looking up IFSC...</p>}
              <FieldError message={ifscError} />
            </div>
            <div />
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Bank Name</label>
              <input
                value={bankForm.bankName}
                onChange={(e) => setBankForm({ ...bankForm, bankName: e.target.value })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Branch</label>
              <input
                value={bankForm.bankBranch}
                onChange={(e) => setBankForm({ ...bankForm, bankBranch: e.target.value })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Account Number</label>
              <input
                value={bankForm.bankAccountNumber}
                onChange={(e) => setBankForm({ ...bankForm, bankAccountNumber: e.target.value, reenterBankAccountNumber: e.target.value })}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
            {bankMismatch && (
              <p className="col-span-2 text-xs text-rose-600">Account number changed inconsistently - re-enter it once, cleanly, in the field above.</p>
            )}
            <div className="col-span-2">
              <DocumentUploadField
                label="Cancelled Cheque / Bank Proof"
                category="BANK_PROOF"
                maxSizeLabel="2MB (PDF/JPG/PNG)"
                acceptHint=".pdf,.jpg,.jpeg,.png"
                currentFileName={bankForm.cancelledChequeS3Key ? bankForm.cancelledChequeS3Key.split('/').pop() : null}
                onUploaded={(res) => setBankForm({ ...bankForm, cancelledChequeS3Key: res.fileS3Key })}
              />
            </div>
          </div>
        )}

        {tab === 'Address' && (
          <div className="space-y-4">
            <div>
              <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">Permanent Address</p>
              <PincodeAddressFields value={permanent} onChange={(patch) => setPermanent((prev) => ({ ...prev, ...patch }))} />
            </div>

            <label className="flex items-center gap-2 text-sm text-slate-700">
              <input type="checkbox" checked={presentSameAsPermanent} onChange={(e) => setPresentSameAsPermanent(e.target.checked)} />
              Present address same as permanent
            </label>

            {!presentSameAsPermanent && (
              <div>
                <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">Present Address</p>
                <PincodeAddressFields value={present} onChange={(patch) => setPresent((prev) => ({ ...prev, ...patch }))} />
              </div>
            )}
          </div>
        )}

        {tab === 'Qualifications' && <EmployeeQualificationsPanel employeeId={employee.id} />}
        {tab === 'Past Service' && <EmployeePastServicePanel employeeId={employee.id} />}
        {tab === 'Family & Nominees' && <EmployeeFamilyNomineesPanel employeeId={employee.id} />}
        {tab === 'Company Accommodation' && <EmployeeQuarterAllotmentsPanel employeeId={employee.id} />}

        {saveableTab && (
          <PrimaryButton type="submit" disabled={updateMutation.isPending || !formValid} className="mt-2 w-full justify-center">
            {tab === 'Bank Account' ? 'Save Bank Account' : `Save ${tab}`}
          </PrimaryButton>
        )}
      </form>
    </Modal>
  )
}
