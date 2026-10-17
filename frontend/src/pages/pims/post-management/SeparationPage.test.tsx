import { beforeEach, describe, it, expect, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { renderWithProviders } from '../../../test/renderWithProviders'
import { SeparationPage } from './SeparationPage'
import { apiClient } from '../../../api/client'

vi.mock('../../../api/client', () => ({ apiClient: { post: vi.fn(), get: vi.fn() } }))

let permissions: string[] = []
vi.mock('../../../auth/AuthContext', () => ({ useAuth: () => ({ me: permissions.length ? { permissions } : null }) }))

beforeEach(() => { permissions = []; vi.clearAllMocks() })

// ------ permission / no-access ------

describe('no-access guard', () => {
  it('shows no-access when user has no permissions', () => {
    renderWithProviders(<SeparationPage />)
    expect(screen.getByText(/No access/)).toBeInTheDocument()
    expect(screen.queryByRole('button')).not.toBeInTheDocument()
  })

  it('shows management UI when user has WORKFORCE_SEPARATION_VIEW only', () => {
    permissions = ['WORKFORCE_SEPARATION_VIEW']
    renderWithProviders(<SeparationPage />)
    expect(screen.queryByText(/No access/)).not.toBeInTheDocument()
    // View-only: no Create draft button, but Load is available
    expect(screen.queryByRole('button', { name: 'Create draft' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Load' })).toBeInTheDocument()
  })
})

// ------ reason / evidence validation ------

describe('create form validation', () => {
  it('shows all five frozen reasons', () => {
    permissions = ['WORKFORCE_SEPARATION_SUBMIT']
    renderWithProviders(<SeparationPage />)
    for (const r of ['RETIREMENT', 'RESIGNATION', 'TERMINATION', 'DEATH', 'DEPUTATION_OUT'])
      expect(screen.getByRole('option', { name: r })).toBeInTheDocument()
  })

  it('requires employee, post, date, and evidence before calling API', async () => {
    permissions = ['WORKFORCE_SEPARATION_SUBMIT']
    renderWithProviders(<SeparationPage />)
    await userEvent.click(screen.getByRole('button', { name: 'Create draft' }))
    expect(screen.getByText(/required/)).toBeInTheDocument()
    expect(vi.mocked(apiClient.post)).not.toHaveBeenCalled()
  })

  it('renders explicit server failure message', async () => {
    permissions = ['WORKFORCE_SEPARATION_SUBMIT']
    vi.mocked(apiClient.post).mockRejectedValueOnce(new Error('failed'))
    renderWithProviders(<SeparationPage />)
    const user = userEvent.setup()
    const inputs = screen.getAllByRole('textbox')
    await user.type(inputs[0], '1')
    await user.type(inputs[1], '2')
    await user.type(inputs[2], 'evidence-ref')
    const dateInput = screen.getByLabelText(/Effective date/i)
    await user.type(dateInput, '2026-10-01')
    await user.click(screen.getByRole('button', { name: 'Create draft' }))
    expect(await screen.findByText(/Request failed/)).toBeInTheDocument()
  })
})

// ------ submit / approve / effective state buttons ------

describe('status-driven action buttons', () => {
  it('shows Submit button for DRAFT status when user can submit', async () => {
    permissions = ['WORKFORCE_SEPARATION_SUBMIT', 'WORKFORCE_SEPARATION_VIEW']
    vi.mocked(apiClient.get).mockResolvedValueOnce({
      data: {
        id: 1, requestNumber: 'SEP-001', status: 'DRAFT',
        reason: 'RETIREMENT', effectiveDate: '2026-10-01', evidenceReference: 'EV-01',
      },
    })
    renderWithProviders(<SeparationPage />)
    await userEvent.type(screen.getByLabelText(/Request ID/i), '1')
    await userEvent.click(screen.getByRole('button', { name: 'Load' }))
    await waitFor(() => expect(screen.getByText(/SEP-001/)).toBeInTheDocument())
    expect(screen.getByRole('button', { name: 'Submit' })).toBeInTheDocument()
  })

  it('shows Approve button for SUBMITTED status when user can approve', async () => {
    permissions = ['WORKFORCE_SEPARATION_APPROVE', 'WORKFORCE_SEPARATION_VIEW']
    vi.mocked(apiClient.get).mockResolvedValueOnce({
      data: {
        id: 2, requestNumber: 'SEP-002', status: 'SUBMITTED',
        reason: 'RESIGNATION', effectiveDate: '2026-10-01', evidenceReference: 'EV-02',
        submittedBy: 'maker@jci',
      },
    })
    renderWithProviders(<SeparationPage />)
    await userEvent.type(screen.getByLabelText(/Request ID/i), '2')
    await userEvent.click(screen.getByRole('button', { name: 'Load' }))
    await waitFor(() => expect(screen.getByText(/SEP-002/)).toBeInTheDocument())
    expect(screen.getByRole('button', { name: 'Approve' })).toBeInTheDocument()
  })

  it('shows Effect button for APPROVED status when user can approve', async () => {
    permissions = ['WORKFORCE_SEPARATION_APPROVE', 'WORKFORCE_SEPARATION_VIEW']
    vi.mocked(apiClient.get).mockResolvedValueOnce({
      data: {
        id: 3, requestNumber: 'SEP-003', status: 'APPROVED',
        reason: 'TERMINATION', effectiveDate: '2026-10-01', evidenceReference: 'EV-03',
      },
    })
    renderWithProviders(<SeparationPage />)
    await userEvent.type(screen.getByLabelText(/Request ID/i), '3')
    await userEvent.click(screen.getByRole('button', { name: 'Load' }))
    await waitFor(() => expect(screen.getByText(/SEP-003/)).toBeInTheDocument())
    expect(screen.getByRole('button', { name: /Effect/i })).toBeInTheDocument()
  })

  it('does not show mutation controls to view-only users', async () => {
    permissions = ['WORKFORCE_SEPARATION_VIEW']
    vi.mocked(apiClient.get).mockResolvedValueOnce({
      data: {
        id: 4, requestNumber: 'SEP-004', status: 'APPROVED',
        reason: 'DEATH', effectiveDate: '2026-10-01', evidenceReference: 'EV-04',
      },
    })
    renderWithProviders(<SeparationPage />)
    await userEvent.type(screen.getByLabelText(/Request ID/i), '4')
    await userEvent.click(screen.getByRole('button', { name: 'Load' }))
    await waitFor(() => expect(screen.getByText(/SEP-004/)).toBeInTheDocument())
    expect(screen.queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Effect/i })).not.toBeInTheDocument()
  })
})

// ------ vacancy display ------

describe('vacancy display after effect', () => {
  it('shows vacancy released message when movementRequestId is set', async () => {
    permissions = ['WORKFORCE_SEPARATION_VIEW']
    vi.mocked(apiClient.get).mockResolvedValueOnce({
      data: {
        id: 5, requestNumber: 'SEP-005', status: 'EFFECTIVE',
        reason: 'RETIREMENT', effectiveDate: '2026-10-01', evidenceReference: 'EV-05',
        movementRequestId: 99,
      },
    })
    renderWithProviders(<SeparationPage />)
    await userEvent.type(screen.getByLabelText(/Request ID/i), '5')
    await userEvent.click(screen.getByRole('button', { name: 'Load' }))
    await waitFor(() => expect(screen.getByText(/Post vacancy released/)).toBeInTheDocument())
    expect(screen.getByText(/movement #99/)).toBeInTheDocument()
  })
})

// ------ action failures ------

describe('action failure messages', () => {
  it('shows failure message when effect action fails', async () => {
    permissions = ['WORKFORCE_SEPARATION_APPROVE', 'WORKFORCE_SEPARATION_VIEW']
    vi.mocked(apiClient.get).mockResolvedValueOnce({
      data: {
        id: 6, requestNumber: 'SEP-006', status: 'APPROVED',
        reason: 'DEPUTATION_OUT', effectiveDate: '2026-10-01', evidenceReference: 'EV-06',
      },
    })
    vi.mocked(apiClient.post).mockRejectedValueOnce(new Error('failed'))
    renderWithProviders(<SeparationPage />)
    await userEvent.type(screen.getByLabelText(/Request ID/i), '6')
    await userEvent.click(screen.getByRole('button', { name: 'Load' }))
    await waitFor(() => screen.getByText(/SEP-006/))
    await userEvent.click(screen.getByRole('button', { name: /Effect/i }))
    await waitFor(() => expect(screen.getByText(/effect failed/i)).toBeInTheDocument())
  })
})

// ------ immutable timeline ------

describe('immutable audit timeline', () => {
  it('renders timeline entries with action, actor, role, and time columns', async () => {
    permissions = ['WORKFORCE_SEPARATION_VIEW']
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({
        data: {
          id: 7, requestNumber: 'SEP-007', status: 'EFFECTIVE',
          reason: 'RETIREMENT', effectiveDate: '2026-10-01', evidenceReference: 'EV-07',
          movementRequestId: 100,
        },
      })
      .mockResolvedValueOnce({
        data: [
          { id: 1, action: 'CREATE',  actor: 'maker@jci', actorRole: 'HR_ADMIN_PERS', occurredAt: '2026-10-01T05:00:00Z' },
          { id: 2, action: 'SUBMIT',  actor: 'maker@jci', actorRole: 'HR_ADMIN_PERS', occurredAt: '2026-10-01T06:00:00Z' },
          { id: 3, action: 'APPROVE', actor: 'checker@jci', actorRole: 'HR_ADMIN', occurredAt: '2026-10-01T07:00:00Z' },
          { id: 4, action: 'EFFECT',  actor: 'checker@jci', actorRole: 'HR_ADMIN', occurredAt: '2026-10-01T08:00:00Z',
            beforeSnapshot: '{"postVacancyStatus":"OCCUPIED"}', afterSnapshot: '{"postVacancyStatus":"VACANT"}' },
        ],
      })
    renderWithProviders(<SeparationPage />)
    await userEvent.type(screen.getByLabelText(/Request ID/i), '7')
    await userEvent.click(screen.getByRole('button', { name: 'Load' }))
    await waitFor(() => screen.getByText(/SEP-007/))
    await userEvent.click(screen.getByRole('button', { name: /Load audit timeline/i }))
    await waitFor(() => expect(screen.getByTestId('audit-timeline')).toBeInTheDocument())
    expect(screen.getByText('CREATE')).toBeInTheDocument()
    expect(screen.getByText('EFFECT')).toBeInTheDocument()
    expect(screen.getAllByText('maker@jci').length).toBeGreaterThan(0)
    expect(screen.getAllByText('HR_ADMIN_PERS').length).toBeGreaterThan(0)
    expect(screen.getByText('Audit timeline (4 entries)')).toBeInTheDocument()
  })
})
