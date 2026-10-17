import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { renderWithProviders } from '../../test/renderWithProviders'
import { apiClient } from '../../api/client'
import { ToastProvider } from '../common/ToastProvider'
import type { EmployeeResponse, SocialProfileResponse } from '../../types/api'
import { EditEmployeeModal } from './EditEmployeeModal'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), put: vi.fn(), patch: vi.fn(), delete: vi.fn() } }))

const DISABILITY_TYPES = [
  { id: 11, code: 'VH', label: 'Visually Handicapped (VH)' },
  { id: 12, code: 'HH', label: 'Hearing Handicapped (HH)' },
  { id: 13, code: 'OH', label: 'Orthopedically Handicapped (OH)' },
  { id: 14, code: 'MH', label: 'Multiple Handicapped (MH)' },
]

function employee(overrides: Partial<EmployeeResponse> = {}): EmployeeResponse {
  return {
    id: 7, employeeCode: 'E0007', cpfAcNo: 'CPF7', uanNo: null, salutation: 'MR', firstName: 'Asha', middleName: null, lastName: 'Rao', fullName: 'Asha Rao',
    gender: 'FEMALE', dateOfBirth: '1990-01-01', maritalStatus: 'SINGLE', bloodGroup: null, nationality: 'Indian', motherTongue: null, panNumber: 'ABCDE1234F',
    aadhaarRefNumber: null, personalEmail: 'a@example.com', officialEmail: null, phone: '9876543210', officialMobile: null, dateOfJoining: '2020-01-01',
    departmentId: 1, departmentName: 'IT', designationId: 1, designationTitle: 'Officer', roId: null, roName: null, dpcId: null, dpcName: null, payScaleId: null,
    payScaleGrade: null, status: 'ACTIVE', geofenceExempted: false, officeType: null, createdAt: '', updatedAt: '', employmentCategory: null, superannuationDate: null,
    postId: null, postCode: null, postTitle: null, isNpsEligible: false, isEpsEligible: false, isEpsHigherPensionEligible: false, pranNumber: null, religionId: null,
    religionCode: null, religionLabel: null, nationalMinorityClassification: null, heightFeet: null, heightInches: null, serviceBookNumber: null,
    motherLanguageId: null, motherLanguageLabel: null, personalMarkOfIdentification: null,
    ...overrides,
  }
}

function social(overrides: Partial<SocialProfileResponse> = {}): SocialProfileResponse {
  return {
    id: 1, employeeId: 7, socialCategory: 'GEN', subCasteCommunity: null, isPwbd: false, disabilityType: null, disabilityTypeId: null, disabilityTypeCode: null,
    disabilityTypeLabel: null, disabilityPercentage: null, disabilityPercentageBand: null, isExServiceman: false, isEws: false, ...overrides,
  }
}

function setup(emp: EmployeeResponse, socialProfile: SocialProfileResponse | null) {
  vi.mocked(apiClient.get).mockImplementation((async (url: string) => {
    if (url === `/employees/${emp.id}`) return { data: emp, status: 200 }
    if (url === `/employees/${emp.id}/social-profile`) return socialProfile ? { data: socialProfile, status: 200 } : { data: null, status: 204 }
    if (url === '/v1/master/disability-types') return { data: DISABILITY_TYPES, status: 200 }
    return { data: [], status: 200 }
  }) as never)
  vi.mocked(apiClient.put).mockResolvedValue({ data: {} } as never)
  return renderWithProviders(
    <ToastProvider>
      <EditEmployeeModal employeeId={emp.id} onClose={vi.fn()} />
    </ToastProvider>,
  )
}

const optionNames = (select: HTMLElement) => within(select).getAllByRole('option').map((o) => o.textContent)

beforeEach(() => vi.clearAllMocks())

describe('Edit Employee - personal fields', () => {
  it('offers Transgender, Legally Separated and a blood-group placeholder, with no Unknown', async () => {
    setup(employee(), null)
    await screen.findByLabelText('First Name')

    expect(optionNames(screen.getByLabelText('Gender'))).toEqual(['Male', 'Female', 'Transgender', 'Other', 'Prefer not to say'])
    expect(optionNames(screen.getByLabelText('Marital Status'))).toContain('Legally Separated')
    const blood = optionNames(screen.getByLabelText('Blood Group'))
    expect(blood[0]).toBe('Select blood group')
    expect(blood).not.toContain('Unknown')
    // a historical null blood group is shown as the empty placeholder, not blanked into a wrong value
    expect(screen.getByLabelText('Blood Group')).toHaveValue('')
  })

  it('lets a person with no last name be saved, and sends the optional parts as null', async () => {
    const user = userEvent.setup()
    setup(employee({ lastName: null as unknown as string }), null)
    await screen.findByLabelText('First Name')

    expect(screen.getByLabelText(/Last Name/)).toHaveValue('')
    expect(screen.getByRole('button', { name: 'Save Changes' })).toBeEnabled()

    await user.click(screen.getByRole('button', { name: 'Save Changes' }))
    await waitFor(() =>
      expect(apiClient.put).toHaveBeenCalledWith('/employees/7', expect.objectContaining({ firstName: 'Asha', middleName: null, lastName: null })),
    )
  })

  it('validates only the name parts that were changed, so a legacy name never blocks an unrelated edit', async () => {
    const user = userEvent.setup()
    setup(employee({ firstName: 'Anne-Marie', lastName: "D'Souza" }), null)
    await screen.findByLabelText('First Name')

    // legacy hyphen/apostrophe present but untouched: no error, save allowed
    expect(screen.queryByText(/letters and single spaces only/)).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Save Changes' })).toBeEnabled()

    await user.type(screen.getByLabelText(/Middle Name/), 'K9')
    expect(await screen.findByText(/Middle name may contain letters and single spaces only/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Save Changes' })).toBeDisabled()

    await user.clear(screen.getByLabelText(/Middle Name/))
    await user.type(screen.getByLabelText(/Middle Name/), '  Kumar   Singh ')
    expect(screen.getByRole('button', { name: 'Save Changes' })).toBeEnabled()
    await user.click(screen.getByRole('button', { name: 'Save Changes' }))
    await waitFor(() => expect(apiClient.put).toHaveBeenCalledWith('/employees/7', expect.objectContaining({ middleName: 'Kumar Singh' })))
  })

  it('requires the first name', async () => {
    const user = userEvent.setup()
    setup(employee(), null)
    await user.clear(await screen.findByLabelText('First Name'))
    expect(await screen.findByText('First name is required.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Save Changes' })).toBeDisabled()
  })
})

describe('Edit Employee - disability', () => {
  it('saves the band and upper-cased UDID and never sends the percentage', async () => {
    const user = userEvent.setup()
    setup(employee(), social())
    await user.click(await screen.findByLabelText(/Person with Benchmark Disability/))

    await screen.findByRole('option', { name: 'Hearing Handicapped (HH)' })
    expect(optionNames(screen.getByLabelText('Disability Type'))).toEqual(['Select...', ...DISABILITY_TYPES.map((t) => t.label)])
    expect(optionNames(screen.getByLabelText('Disability Percentage'))).toEqual(['Select...', 'Below 40%', '40% and above'])
    expect(screen.queryByLabelText(/Certified Disability Percentage/i)).not.toBeInTheDocument()

    await user.selectOptions(screen.getByLabelText('Disability Type'), '12')
    await user.selectOptions(screen.getByLabelText('Disability Percentage'), 'AT_LEAST_40')
    await user.type(screen.getByLabelText(/UDID/), 'ab1234567890123456')
    expect(screen.getByLabelText(/UDID/)).toHaveValue('AB1234567890123456')
    expect(screen.getByText(/Double TA eligibility:\s*eligible/)).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Save Social Profile' }))
    await waitFor(() =>
      expect(apiClient.put).toHaveBeenCalledWith(
        '/employees/7/social-profile',
        expect.objectContaining({ isPwbd: true, disabilityTypeId: 12, disabilityBand: 'AT_LEAST_40', udid: 'AB1234567890123456', disabilityPercentage: null }),
      ),
    )
  })

  it('shows a retired legacy type with its suggested replacement, and the preserved percentage, without applying anything', async () => {
    setup(
      employee(),
      social({
        isPwbd: true, disabilityTypeId: 5, disabilityTypeLabel: 'Hearing Impairment', disabilityTypeActive: false, suggestedDisabilityTypeCode: 'HH',
        disabilityPercentage: 45, disabilityBand: 'AT_LEAST_40', udidMissing: true, udid: null,
      }),
    )
    await screen.findByLabelText('Disability Type')

    expect(screen.getByLabelText('Disability Type')).toHaveValue('5')
    expect(screen.getByRole('option', { name: /Hearing Impairment \(retired - HR review\)/ })).toBeInTheDocument()
    expect(screen.getByText(/Suggested replacement: Hearing Handicapped \(HH\) - not applied automatically/)).toBeInTheDocument()
    expect(screen.getByText(/Historical certified percentage on record: 45%/)).toBeInTheDocument()
    expect(screen.getByText(/No UDID is recorded for this employee yet/)).toBeInTheDocument()
  })

  it('shows the server field-level errors against the offending disability fields', async () => {
    const user = userEvent.setup()
    setup(employee(), social({ isPwbd: true, disabilityTypeId: 11, disabilityBand: 'BELOW_40' }))
    vi.mocked(apiClient.put).mockRejectedValue(
      Object.assign(new Error('bad'), {
        isAxiosError: true,
        response: { status: 400, data: { message: 'x', status: 400, fieldErrors: [{ field: 'udid', message: 'This UDID is already recorded for another employee.' }] } },
      }),
    )
    await user.type(await screen.findByLabelText(/UDID/), 'AB1234567890123456')
    await user.click(screen.getByRole('button', { name: 'Save Social Profile' }))
    expect(await screen.findByText('This UDID is already recorded for another employee.')).toBeInTheDocument()
  })
})
