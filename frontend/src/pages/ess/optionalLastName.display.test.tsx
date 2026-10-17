import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { renderWithProviders } from '../../test/renderWithProviders'
import { ToastProvider } from '../../components/common/ToastProvider'
import { apiClient } from '../../api/client'
import { ProfilePage } from './ProfilePage'
import { LeavePage } from './LeavePage'
import { OnboardingDraftsPage } from '../hr/OnboardingDraftsPage'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('../../auth/AuthContext', () => ({ useAuth: () => ({ employeeId: 1, me: { employeeId: 1, roles: [], permissions: [] } }) }))

// LeavePage's children are irrelevant here; the ledger modal stub exposes the label the page passes it.
vi.mock('../../components/leave/LeaveApplicationForm', () => ({ LeaveApplicationForm: () => null }))
vi.mock('../../components/leave/CombinedLeaveApplicationForm', () => ({ CombinedLeaveApplicationForm: () => null }))
vi.mock('../../components/leave/StandaloneRhApplicationForm', () => ({ StandaloneRhApplicationForm: () => null }))
vi.mock('../../components/leave/StationLeaveForm', () => ({ StationLeaveForm: () => null }))
vi.mock('../../components/leave/LeaveRecordCard', () => ({ LeaveRecordCard: () => null }))
vi.mock('../../components/leave/LeaveBalanceSplitCard', () => ({ LeaveBalanceSplitCard: () => null }))
vi.mock('../../components/leave/LeaveRoutingModal', () => ({ LeaveRoutingModal: () => null }))
vi.mock('../../components/leave/MyApplications', () => ({ MyApplications: () => null }))
vi.mock('../../components/leave/LeavePolicyPanel', () => ({ LeavePolicyPanel: () => null }))
vi.mock('../../components/leave/LeaveConversion', () => ({ LeaveConversionPanel: () => null }))
vi.mock('../../components/leave/LinkOfficerAssignmentsCard', () => ({ LinkOfficerAssignmentsCard: () => null }))
vi.mock('../../components/leave/LeaveOverviewCard', () => ({
  LeaveOverviewCard: ({ onOpenAccount }: { onOpenAccount: () => void }) => <button onClick={onOpenAccount}>open ledger</button>,
}))
vi.mock('../../components/leave/ElLedgerModal', () => ({
  ElLedgerModal: ({ employeeLabel }: { employeeLabel: string }) => <output aria-label="ledger label">{employeeLabel}</output>,
}))

const employee = (names: { firstName: string; middleName?: string | null; lastName?: string | null }) => ({
  id: 1, employeeCode: 'T-1', fullName: 'ignored', status: 'ACTIVE', personalEmail: 'test@example.com', phone: '9876543210', dateOfJoining: '2020-01-01',
  dateOfBirth: '1990-01-01', gender: 'FEMALE', maritalStatus: 'SINGLE', nationality: 'Indian', panNumber: 'ABCDE1234F', departmentName: 'HR',
  designationTitle: 'Officer', geofenceExempted: false, ...names,
})

function mockEmployee(names: Parameters<typeof employee>[0], fullName?: string) {
  vi.mocked(apiClient.get).mockImplementation((async (url: string) => {
    if (url === '/employees/1') return { data: { ...employee(names), fullName: fullName ?? names.firstName } }
    return { data: [] }
  }) as never)
}

beforeEach(() => vi.clearAllMocks())

describe('ProfilePage avatar initials', () => {
  it('shows both initials when a last name exists', async () => {
    mockEmployee({ firstName: 'Asha', lastName: 'Rao' }, 'Asha Rao')
    renderWithProviders(<ProfilePage />)
    expect(await screen.findByText('AR')).toBeInTheDocument()
  })

  it.each([null, undefined, '', '   '])('does not crash and shows only the first initial for last name %j', async (lastName) => {
    mockEmployee({ firstName: 'Asha', lastName })
    renderWithProviders(<ProfilePage />)
    expect(await screen.findByText('A')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Asha' })).toBeInTheDocument()
    expect(document.body.textContent).not.toMatch(/undefined|null/)
  })
})

describe('LeavePage name display', () => {
  async function openLedger() {
    const user = userEvent.setup()
    renderWithProviders(<LeavePage />)
    await user.click(await screen.findByRole('button', { name: 'open ledger' }))
  }

  it('shows first and last name and the ledger label for a full name', async () => {
    mockEmployee({ firstName: 'Asha', lastName: 'Rao' })
    await openLedger()
    expect(await screen.findByText('Asha Rao')).toBeInTheDocument()
    expect(screen.getByLabelText('ledger label')).toHaveTextContent('T-1 · Asha Rao')
  })

  it.each([null, undefined, '', '   '])('renders no "null"/"undefined" and no dangling space for last name %j', async (lastName) => {
    mockEmployee({ firstName: 'Asha', lastName })
    await openLedger()
    expect(await screen.findByText('Asha')).toBeInTheDocument()
    expect(screen.getByLabelText('ledger label').textContent).toBe('T-1 · Asha')
    expect(document.body.textContent).not.toMatch(/undefined|null/)
  })
})

describe('OnboardingDraftsPage candidate name', () => {
  const draft = (personal: unknown) => ({
    id: 9, draftCode: 'OB-9', employeeCode: '', currentStep: 1, status: 'IN_PROGRESS', completionPercentage: 10, personal,
    createdAt: '2026-09-01T00:00:00Z', updatedAt: '2026-09-01T00:00:00Z', submittedAt: null,
  })

  function renderDrafts(personal: unknown) {
    vi.mocked(apiClient.get).mockResolvedValue({ data: { content: [draft(personal)], totalElements: 1 } } as never)
    return renderWithProviders(
      <ToastProvider>
        <OnboardingDraftsPage />
      </ToastProvider>,
    )
  }

  it.each([null, undefined, '', '  '])('shows just the first name when the draft has last name %j', async (lastName) => {
    renderDrafts({ firstName: 'Asha', lastName })
    expect(await screen.findByText('Asha')).toBeInTheDocument()
    expect(document.body.textContent).not.toMatch(/undefined|null/)
  })

  it('keeps the normal first + last display', async () => {
    renderDrafts({ firstName: 'Asha', lastName: 'Rao' })
    expect(await screen.findByText('Asha Rao')).toBeInTheDocument()
  })

  it('still shows "Not yet named" when nothing is filled in', async () => {
    renderDrafts(null)
    expect(await screen.findByText('Not yet named')).toBeInTheDocument()
  })
})
