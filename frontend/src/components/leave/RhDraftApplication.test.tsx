import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { RhDraftApplication } from './RhDraftApplication'
import { MyApplications } from './MyApplications'
import { apiClient } from '../../api/client'
import type { LeaveApplicationResponse } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn() } }))
beforeEach(() => vi.resetAllMocks())
afterEach(cleanup)

function wrapper(children: React.ReactNode) {
  return <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>{children}</QueryClientProvider>
}

it('shows the saved RH draft and opens its application ID', async () => {
  vi.mocked(apiClient.get).mockResolvedValue({ data: { total: 1, items: [{ applicationNumber: 'LV-151', applicationType: 'RH', startDate: '2026-11-09', endDate: '2026-11-09', submittedAt: '2026-11-02T09:10:21Z', status: 'DRAFT', nonDebit: false, cancellable: true }] } })
  const open = vi.fn()
  render(wrapper(<MyApplications onOpen={open} />))
  fireEvent.click(await screen.findByRole('button', { name: 'Open draft' }))
  expect(open).toHaveBeenCalledWith(151)
  expect(screen.getByText('DRAFT')).toBeTruthy()
})

it.each(['submit', 'cancel'] as const)('can %s an RH draft through its dedicated lifecycle', async operation => {
  const draft = { id: 151, status: 'DRAFT', leaveTypeCode: 'RH', startDate: '2026-11-09', reason: 'Govardhan Puja' } as LeaveApplicationResponse
  const saved = { ...draft, status: operation === 'submit' ? 'PENDING_APPROVAL' : 'CANCELLED' }
  vi.mocked(apiClient.post).mockResolvedValue({ data: saved })
  const onSaved = vi.fn()
  render(wrapper(<RhDraftApplication application={draft} onSaved={onSaved} />))
  expect(apiClient.post).not.toHaveBeenCalled()
  fireEvent.click(screen.getByRole('button', { name: operation === 'submit' ? 'Submit RH' : 'Withdraw draft' }))
  await waitFor(() => expect(onSaved).toHaveBeenCalledWith(saved))
  expect(apiClient.post).toHaveBeenCalledExactlyOnceWith(`/leave-applications/151/${operation}`)
})
