import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { beforeEach, expect, it, vi } from 'vitest'
import { apiClient } from '../../api/client'
import { StandaloneRhApplicationForm } from './StandaloneRhApplicationForm'
import { LegacyCombinedLeaveApplicationForm as CombinedLeaveApplicationForm } from './CombinedLeaveApplicationForm'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn() } }))
beforeEach(() => vi.resetAllMocks())

const holidays = [
  { holidayId: 1, holidayDate: '2026-09-14', holidayName: 'Expired RH', eligible: false, reason: 'Application period expired' },
  { holidayId: 2, holidayDate: '2026-11-09', holidayName: 'Already applied RH', eligible: false, reason: 'An active RH application already exists for this date' },
  { holidayId: 3, holidayDate: '2026-11-16', holidayName: 'Chhat Puja', eligible: true, reason: null },
  { holidayId: 4, holidayDate: '2026-12-24', holidayName: 'Christmas Eve', eligible: true, reason: null },
]
function renderForm(form: React.ReactNode) {
  return render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>{form}</QueryClientProvider>)
}

it('removes expired and unavailable RH dates and displays eligible dates as DD-MM-YYYY', async () => {
  vi.mocked(apiClient.get).mockResolvedValue({ data: holidays })
  renderForm(<StandaloneRhApplicationForm onSaved={vi.fn()} />)
  expect(await screen.findByRole('option', { name: '16-11-2026 — Chhat Puja' })).toBeTruthy()
  expect(screen.getByRole('option', { name: '24-12-2026 — Christmas Eve' })).toBeTruthy()
  expect(screen.queryByRole('option', { name: /Expired RH/ })).toBeNull()
  expect(screen.queryByRole('option', { name: /Already applied RH/ })).toBeNull()
  expect(screen.getAllByRole('option')).toHaveLength(3)
})

it('explains when none of the published RH dates can currently be applied for', async () => {
  vi.mocked(apiClient.get).mockResolvedValue({ data: holidays.filter(h => !h.eligible) })
  renderForm(<StandaloneRhApplicationForm onSaved={vi.fn()} />)
  expect(await screen.findByText('No RH dates are currently available for you to apply for in this year.')).toBeTruthy()
  expect(screen.getAllByRole('option')).toHaveLength(1)
  expect(screen.getByRole('button', { name: 'Submit RH' })).toBeDisabled()
})

it('offers only eligible adjacent RH dates in combined applications with formatted dates', async () => {
  vi.mocked(apiClient.get).mockImplementation(async (url, config) => ({ data: url === '/leave-applications/combined/rh-date'
    ? { rhDate: (config?.params as { boundary?: string } | undefined)?.boundary === '2026-11-15' ? '2026-11-16' : '2026-11-09' }
    : url === '/leave-types'
    ? { content: [{ id: 1, code: 'CL', name: 'Casual Leave' }, { id: 2, code: 'RH', name: 'Restricted Holiday' }] }
    : holidays }))
  renderForm(<CombinedLeaveApplicationForm onSaved={vi.fn()} />)
  fireEvent.change(screen.getByLabelText('CL From Date'), { target: { value: '15-11-2026' } })
  fireEvent.change(screen.getByLabelText('CL To Date'), { target: { value: '15-11-2026' } })
  expect(await screen.findByRole('option', { name: 'Chhat Puja (16-11-2026)' })).toBeTruthy()
  expect(screen.queryByRole('option', { name: /Christmas Eve|Expired RH|Already applied RH/ })).toBeNull()
  expect(screen.getByText(/RH will be applied for 16-11-2026/)).toBeTruthy()
  fireEvent.change(screen.getByLabelText('CL To Date'), { target: { value: '08-11-2026' } })
  await waitFor(() => expect(screen.queryByRole('option', { name: /Chhat Puja/ })).toBeNull())
  expect(screen.getByRole('button', { name: 'Submit Combined Application' })).toBeDisabled()
  expect(await screen.findByText(/No eligible restricted holiday is available on 09-11-2026/)).toBeTruthy()
})

it('uses the employee calendar to offer RH on 9 November after CL on the sixth', async () => {
  vi.mocked(apiClient.get).mockImplementation(async url => ({ data: url === '/leave-types'
    ? { content: [{ id: 1, code: 'CL', name: 'Casual Leave' }, { id: 2, code: 'RH', name: 'Restricted Holiday' }] }
    : url === '/leave-applications/combined/rh-date' ? { rhDate: '2026-11-09' }
    : [{ holidayId: 9, holidayDate: '2026-11-09', holidayName: 'Govardhan Puja', eligible: true }] }))
  renderForm(<CombinedLeaveApplicationForm onSaved={vi.fn()} />)
  fireEvent.change(screen.getByLabelText('CL From Date'), { target: { value: '06-11-2026' } })
  fireEvent.change(screen.getByLabelText('CL To Date'), { target: { value: '06-11-2026' } })
  expect(await screen.findByRole('option', { name: 'Govardhan Puja (09-11-2026)' })).toBeTruthy()
  expect(screen.getByText(/RH will be applied for 09-11-2026/)).toBeTruthy()
  expect(apiClient.get).toHaveBeenCalledWith('/leave-applications/combined/rh-date', { params: { boundary: '2026-11-06', before: false } })
})

