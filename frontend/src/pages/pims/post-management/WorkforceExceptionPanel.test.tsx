import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { renderWithProviders } from '../../../test/renderWithProviders'
import { WorkforceExceptionPanel } from './WorkforceExceptionPanel'
import { apiClient } from '../../../api/client'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), put: vi.fn() } }))

const noTimeline = { data: [] as Array<{ action: string; actor: string; occurredAt: string }> }

beforeEach(() => { vi.clearAllMocks() })

describe('workforce exceptions — permissions', () => {
  it('renders nothing when canSubmit=false and canApprove=false', () => {
    renderWithProviders(<WorkforceExceptionPanel canSubmit={false} canApprove={false} />)
    expect(screen.queryByText(/Planning exceptions/i)).not.toBeInTheDocument()
  })

  it('shows submit form only (no approval controls) for maker', () => {
    renderWithProviders(<WorkforceExceptionPanel canSubmit={true} canApprove={false} />)
    expect(screen.getByLabelText('Finding reference')).toBeInTheDocument()
    expect(screen.getByLabelText('Exception reason')).toBeInTheDocument()
    expect(screen.getByLabelText('Evidence reference')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Create' })).toBeInTheDocument()
    expect(screen.queryByLabelText('Review remarks')).not.toBeInTheDocument()
  })
})

describe('workforce exceptions — validation', () => {
  it('requires finding, reason and evidence', async () => {
    renderWithProviders(<WorkforceExceptionPanel canSubmit canApprove={false} />)
    await userEvent.click(screen.getByRole('button', { name: 'Create' }))
    expect(screen.getByText(/Finding, reason and evidence/i)).toBeInTheDocument()
  })

  it('blocks approve when review remarks are blank', async () => {
    const u = userEvent.setup()
    vi.mocked(apiClient.post).mockResolvedValueOnce({ data: { id: 5 } } as never)
    vi.mocked(apiClient.get).mockResolvedValue(noTimeline as never)
    renderWithProviders(<WorkforceExceptionPanel canSubmit canApprove />)
    await u.type(screen.getByLabelText('Finding reference'), 'F1')
    await u.type(screen.getByLabelText('Exception reason'), 'R1')
    await u.type(screen.getByLabelText('Evidence reference'), 'E1')
    await u.click(screen.getByRole('button', { name: 'Create' }))
    // Wait for approval controls to appear
    expect(await screen.findByLabelText('Review remarks')).toBeInTheDocument()
    // Attempt approve without filling remarks
    await u.click(screen.getByRole('button', { name: 'Approve' }))
    expect(screen.getByText(/Review remarks are required/i)).toBeInTheDocument()
  })
})

describe('workforce exceptions — create and immutable timeline', () => {
  it('creates and displays its immutable timeline', async () => {
    vi.mocked(apiClient.post).mockResolvedValueOnce({ data: { id: 7 } } as never)
    vi.mocked(apiClient.get).mockResolvedValue({ data: [{ action: 'CREATED', actor: 'maker', occurredAt: '2026-10-04' }] } as never)
    renderWithProviders(<WorkforceExceptionPanel canSubmit canApprove />)
    const u = userEvent.setup()
    await u.type(screen.getByLabelText('Finding reference'), 'EXCESS:G1')
    await u.type(screen.getByLabelText('Exception reason'), 'Recorded discrepancy')
    await u.type(screen.getByLabelText('Evidence reference'), 'ORDER-1')
    await u.click(screen.getByRole('button', { name: 'Create' }))
    expect(await screen.findByText(/Immutable timeline/i)).toBeInTheDocument()
  })

  it('switches button label to "Save edit" after exception is created', async () => {
    vi.mocked(apiClient.post).mockResolvedValueOnce({ data: { id: 8 } } as never)
    vi.mocked(apiClient.get).mockResolvedValue(noTimeline as never)
    renderWithProviders(<WorkforceExceptionPanel canSubmit={true} canApprove={false} />)
    const u = userEvent.setup()
    await u.type(screen.getByLabelText('Finding reference'), 'F')
    await u.type(screen.getByLabelText('Exception reason'), 'R')
    await u.type(screen.getByLabelText('Evidence reference'), 'E')
    await u.click(screen.getByRole('button', { name: 'Create' }))
    expect(await screen.findByRole('button', { name: 'Save edit' })).toBeInTheDocument()
  })

  it('shows Submit/Resubmit button after exception is created', async () => {
    vi.mocked(apiClient.post).mockResolvedValueOnce({ data: { id: 9 } } as never)
    vi.mocked(apiClient.get).mockResolvedValue(noTimeline as never)
    renderWithProviders(<WorkforceExceptionPanel canSubmit={true} canApprove={false} />)
    const u = userEvent.setup()
    await u.type(screen.getByLabelText('Finding reference'), 'F')
    await u.type(screen.getByLabelText('Exception reason'), 'R')
    await u.type(screen.getByLabelText('Evidence reference'), 'E')
    await u.click(screen.getByRole('button', { name: 'Create' }))
    expect(await screen.findByRole('button', { name: /Submit \/ Resubmit/i })).toBeInTheDocument()
  })
})

describe('workforce exceptions — approval controls', () => {
  it('shows Approve/Return/Reject when canApprove and exception selected', async () => {
    vi.mocked(apiClient.post).mockResolvedValueOnce({ data: { id: 10 } } as never)
    vi.mocked(apiClient.get).mockResolvedValue(noTimeline as never)
    renderWithProviders(<WorkforceExceptionPanel canSubmit canApprove />)
    const u = userEvent.setup()
    await u.type(screen.getByLabelText('Finding reference'), 'F')
    await u.type(screen.getByLabelText('Exception reason'), 'R')
    await u.type(screen.getByLabelText('Evidence reference'), 'E')
    await u.click(screen.getByRole('button', { name: 'Create' }))
    expect(await screen.findByRole('button', { name: 'Approve' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Return' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Reject' })).toBeInTheDocument()
  })

  it('timeline entries show action, actor, timestamp after approval', async () => {
    const u = userEvent.setup()
    vi.mocked(apiClient.post)
      .mockResolvedValueOnce({ data: { id: 11 } } as never) // create
      .mockResolvedValueOnce({} as never) // approve action
    vi.mocked(apiClient.get).mockResolvedValue({
      data: [
        { action: 'CREATED', actor: 'maker-1', occurredAt: '2026-10-04T08:00:00Z' },
        { action: 'APPROVED', actor: 'checker-1', occurredAt: '2026-10-04T09:00:00Z' },
      ],
    } as never)
    renderWithProviders(<WorkforceExceptionPanel canSubmit canApprove />)
    await u.type(screen.getByLabelText('Finding reference'), 'F')
    await u.type(screen.getByLabelText('Exception reason'), 'R')
    await u.type(screen.getByLabelText('Evidence reference'), 'E')
    await u.click(screen.getByRole('button', { name: 'Create' }))
    await u.type(await screen.findByLabelText('Review remarks'), 'Looks good')
    await u.click(screen.getByRole('button', { name: 'Approve' }))
    await waitFor(() => {
      expect(screen.getByText(/CREATED/)).toBeInTheDocument()
      expect(screen.getByText(/APPROVED/)).toBeInTheDocument()
    })
  })

  it('shows error state when action fails', async () => {
    const u = userEvent.setup()
    vi.mocked(apiClient.post)
      .mockResolvedValueOnce({ data: { id: 12 } } as never) // create
      .mockRejectedValueOnce(new Error('Network error')) // approve fails
    vi.mocked(apiClient.get).mockResolvedValue(noTimeline as never)
    renderWithProviders(<WorkforceExceptionPanel canSubmit canApprove />)
    await u.type(screen.getByLabelText('Finding reference'), 'F')
    await u.type(screen.getByLabelText('Exception reason'), 'R')
    await u.type(screen.getByLabelText('Evidence reference'), 'E')
    await u.click(screen.getByRole('button', { name: 'Create' }))
    await u.type(await screen.findByLabelText('Review remarks'), 'x')
    await u.click(screen.getByRole('button', { name: 'Approve' }))
    expect(await screen.findByText(/exception action could not be completed/i)).toBeInTheDocument()
  })
})
