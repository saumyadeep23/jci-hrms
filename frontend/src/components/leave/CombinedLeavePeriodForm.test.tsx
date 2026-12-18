import { fireEvent, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, expect, it, vi } from 'vitest'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { CombinedLeavePeriodForm } from './CombinedLeavePeriodForm'
vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
const preview = { startDate: '2026-11-06', endDate: '2026-11-10', calendarDays: 5, clDays: 2, rhDays: 1, clAvailable: 2, rhAvailable: 1, sufficient: true, segments: [], days: [{ date: '2026-11-06', kind: 'CL', label: 'Casual Leave' }, { date: '2026-11-07', kind: 'NON_WORKING', label: 'Roster weekly off' }, { date: '2026-11-08', kind: 'NON_WORKING', label: 'Roster weekly off' }, { date: '2026-11-09', kind: 'RH', label: 'Govardhan Puja' }, { date: '2026-11-10', kind: 'CL', label: 'Casual Leave' }] }
beforeEach(() => vi.clearAllMocks())
async function setup(sufficient = true) {
  mockApi({ 'GET /leave-applications/standalone-rh/eligibility': [{ holidayId: 28, holidayDate: '2026-11-09', holidayName: 'Govardhan Puja', eligible: true }], 'POST /leave-applications/combined/period/preview': { ...preview, sufficient }, 'POST /leave-applications/combined/period': { id: 200, startDate: '2026-11-06', endDate: '2026-11-10' } })
  renderWithProviders(<CombinedLeavePeriodForm onSaved={vi.fn()} />)
  fireEvent.change(screen.getByLabelText(/Absence From Date/), { target: { value: '06-11-2026' } })
  fireEvent.change(screen.getByLabelText(/Absence To Date/), { target: { value: '10-11-2026' } })
  await screen.findByRole('option', { name: /Govardhan Puja/ })
  const user = userEvent.setup()
  await user.selectOptions(screen.getByRole('combobox'), '28')
  await user.type(screen.getByLabelText('Reason'), 'Family event')
  await user.click(screen.getByRole('button', { name: 'Preview leave breakdown' }))
  await screen.findByRole('region', { name: 'Combined leave preview' })
  return user
}
it('previews CL → RH → CL and submits one complete request after acknowledgement', async () => {
  const user = await setup()
  expect(screen.getByText('5 calendar days · 2 CL + 1 RH')).toBeInTheDocument()
  expect(screen.getAllByText('None')).toHaveLength(2)
  const submit = screen.getByRole('button', { name: 'Submit complete CL + RH application' })
  expect(submit).toBeDisabled()
  await user.click(screen.getByRole('checkbox', { name: /I have checked/ }))
  await user.click(submit)
  expect(await screen.findByRole('status')).toHaveTextContent('LV-200')
  expect(apiClient.post).toHaveBeenCalledWith('/leave-applications/combined/period', expect.objectContaining({ startDate: '2026-11-06', endDate: '2026-11-10', rhHolidayId: 28 }))
})
it('invalidates preview when dates or reason change', async () => {
  const user = await setup()
  await user.click(screen.getByRole('checkbox', { name: /I have checked/ }))
  await user.type(screen.getByLabelText('Reason'), ' updated')
  expect(screen.getByRole('button', { name: 'Submit complete CL + RH application' })).toBeDisabled()
  expect(screen.getByText(/Generate a fresh preview/)).toBeInTheDocument()
})
it('blocks insufficient balance without submitting a partial leg', async () => {
  await setup(false)
  expect(screen.getByRole('alert')).toHaveTextContent('insufficient')
  expect(screen.getByRole('button', { name: 'Submit complete CL + RH application' })).toBeDisabled()
  await waitFor(() => expect(apiClient.post).not.toHaveBeenCalledWith('/leave-applications/combined/period', expect.anything()))
})



it('keeps the page visible while enabling and editing outstation details', async () => {
  const user = await setup()
  await user.click(screen.getByRole('checkbox', { name: 'Going out of station?' }))
  expect(screen.getByRole('heading', { name: /Combined CL/ })).toBeInTheDocument()
  const departure = screen.getByLabelText('Departure date and time')
  const returned = screen.getByLabelText('Return date and time')
  expect(departure).toBeVisible()
  expect(screen.getByRole('button', { name: 'Preview leave breakdown' })).toBeDisabled()
  fireEvent.change(departure, { target: { value: '2026-11-06T08:00' } })
  expect(screen.getByRole('button', { name: 'Preview leave breakdown' })).toBeDisabled()
  fireEvent.change(returned, { target: { value: '2026-11-05T18:00' } })
  await user.type(screen.getByLabelText('Outstation address'), 'Siliguri')
  await user.type(screen.getByLabelText('Contact details'), '9000012345')
  expect(screen.getByRole('alert')).toHaveTextContent('after departure')
  expect(screen.getByRole('button', { name: 'Preview leave breakdown' })).toBeDisabled()
  fireEvent.change(returned, { target: { value: '2026-11-10T18:00' } })
  expect(screen.getByRole('button', { name: 'Preview leave breakdown' })).toBeEnabled()
  await user.click(screen.getByRole('button', { name: 'Preview leave breakdown' }))
  await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/leave-applications/combined/period/preview', expect.objectContaining({ outstationIntent: true, outstationDepartureAt: new Date('2026-11-06T08:00').toISOString(), outstationReturnAt: new Date('2026-11-10T18:00').toISOString() })))
  fireEvent.change(departure, { target: { value: '' } })
  expect(screen.getByRole('heading', { name: /Combined CL/ })).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Preview leave breakdown' })).toBeDisabled()
  await user.click(screen.getByRole('checkbox', { name: 'Going out of station?' }))
  expect(screen.queryByLabelText('Departure date and time')).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Preview leave breakdown' })).toBeEnabled()
})
