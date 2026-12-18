import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { TravelClaimHrAssessmentModal, type HrAssessment } from './TravelClaimHrAssessmentModal'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))
const url = '/v1/travel-claims/hr/claims/10/hr-assessment'
export const assessment: HrAssessment = {
  snapshotVersion: 7, remarks: null, assessedAt: null,
  totals: { claimedTotal: 3800, recommendedTotal: 2800, advance: 0, netRecommended: 2800 },
  lines: [
    { key: 'LEG:7', component: 'JOURNEY', itemId: 7, date: '2026-11-27', description: 'Leg 7: Own car', claimedAmount: 240, ceilingAmount: 240, defaultAmount: 240, recommendedAmount: 240, remarks: null, daPercent: null, maxDaPercent: null, rateOptions: [], ratePolicyRowId: null, selectedRate: null },
    { key: 'STAY:12', component: 'ACCOMMODATION', itemId: 12, date: '2026-11-26', description: 'Stay 1: Hotel', claimedAmount: 3000, ceilingAmount: 2000, defaultAmount: 2000, recommendedAmount: 2000, remarks: null, daPercent: null, maxDaPercent: null, rateOptions: [], ratePolicyRowId: null, selectedRate: null },
    { key: 'DA:2026-11-26', component: 'DA', itemId: null, date: '2026-11-26', description: 'Daily allowance / OTHERS', claimedAmount: 560, ceilingAmount: 560, defaultAmount: 560, recommendedAmount: 560, remarks: null, daPercent: 100, maxDaPercent: 100, rateOptions: [{ policyRowId: 1, label: 'OTHERS / E3 / 560', amount: 560 }], ratePolicyRowId: 1, selectedRate: 560 },
  ],
}
beforeEach(() => vi.clearAllMocks())
function render(editable = true, canForward = false) {
  mockApi({ [`GET ${url}`]: assessment, [`POST ${url}`]: assessment, 'POST /physical-bill-receipt/forward': {} })
  return renderWithProviders(<TravelClaimHrAssessmentModal claimId={10} editable={editable} canForward={canForward} onClose={vi.fn()} />)
}
describe('HR line-wise amount verification', () => {
  it('prefills journey and hotel limits and requires remarks for reductions', async () => {
    const user = userEvent.setup(); render()
    expect(await screen.findByLabelText('Verified amount LEG:7')).toHaveValue(240)
    expect(screen.getByLabelText('Verified amount STAY:12')).toHaveValue(2000)
    await user.clear(screen.getByLabelText('Verified amount LEG:7'))
    await user.type(screen.getByLabelText('Verified amount LEG:7'), '200')
    await user.click(screen.getByRole('checkbox'))
    expect(screen.getByRole('button', { name: 'Save HR verification' })).toBeDisabled()
    await user.type(screen.getByLabelText('Remarks LEG:7'), 'Distance verified against duty route')
    await user.click(screen.getByRole('checkbox'))
    expect(screen.getByRole('button', { name: 'Save HR verification' })).toBeEnabled()
    await user.click(screen.getByRole('button', { name: 'Save HR verification' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(url, expect.objectContaining({
      snapshotVersion: 7, lines: expect.arrayContaining([expect.objectContaining({ key: 'LEG:7', amount: 200, remarks: 'Distance verified against duty route' })]),
    })))
  })
  it('calculates DA from percentage and selected rate and refuses percentages above entitlement', async () => {
    const user = userEvent.setup(); render()
    const percent = await screen.findByLabelText('DA percentage 2026-11-26')
    expect(screen.getByLabelText('DA rate 2026-11-26')).toHaveValue('1')
    await user.clear(percent); await user.type(percent, '50')
    expect(screen.getAllByText('₹280.00').length).toBeGreaterThan(0)
    await user.type(screen.getByLabelText('Remarks DA:2026-11-26'), 'Meals provided during duty')
    await user.click(screen.getByRole('checkbox'))
    expect(screen.getByRole('button', { name: 'Save HR verification' })).toBeEnabled()
    await user.clear(percent); await user.type(percent, '110')
    await user.click(screen.getByRole('checkbox'))
    expect(screen.getByRole('button', { name: 'Save HR verification' })).toBeDisabled()
  })
  it('saves every line before forwarding the reviewed summary to Finance', async () => {
    const user = userEvent.setup(); render(true, true)
    await screen.findByLabelText('Verified amount LEG:7')
    await user.click(screen.getByRole('checkbox'))
    await user.click(screen.getByRole('button', { name: 'Submit and forward to Finance' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledTimes(2))
    expect(vi.mocked(apiClient.post).mock.calls.map(c => c[0])).toEqual([url, '/v1/travel-claims/hr/claims/10/physical-bill-receipt/forward'])
  })
  it('shows the verified summary read-only to Finance', async () => {
    render(false)
    expect(await screen.findByLabelText('Verified amount LEG:7')).toBeDisabled()
    expect(screen.getByLabelText('DA percentage 2026-11-26')).toBeDisabled()
    expect(screen.queryByRole('button', { name: 'Save HR verification' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Submit and forward to Finance' })).toBeNull()
  })
})
it('formats line dates and permits selecting another city category DA rate for the same scale', async () => {
  const user = userEvent.setup()
  const expanded = structuredClone(assessment)
  expanded.lines[2].rateOptions.push({ policyRowId: 2, label: 'X_CITY / E3 / 700', amount: 700 })
  mockApi({ [`GET ${url}`]: expanded, [`POST ${url}`]: expanded })
  renderWithProviders(<TravelClaimHrAssessmentModal claimId={10} editable onClose={vi.fn()} />)
  await screen.findByLabelText('DA rate 2026-11-26')
  expect(screen.getAllByText('26-11-2026').length).toBeGreaterThan(0)
  expect(screen.getByText('27-11-2026')).toBeInTheDocument()
  expect(screen.queryByText('2026-11-26')).toBeNull()
  await user.selectOptions(screen.getByLabelText('DA rate 2026-11-26'), '2')
  await user.clear(screen.getByLabelText('DA percentage 2026-11-26'))
  await user.type(screen.getByLabelText('DA percentage 2026-11-26'), '50')
  await user.type(screen.getByLabelText('Remarks DA:2026-11-26'), 'Verified half-day allowance')
  await user.click(screen.getByRole('checkbox'))
  await user.click(screen.getByRole('button', { name: 'Save HR verification' }))
  await waitFor(() => expect(apiClient.post).toHaveBeenCalled())
  expect(vi.mocked(apiClient.post).mock.calls[0][1]).toMatchObject({ lines: expect.arrayContaining([expect.objectContaining({ key: 'DA:2026-11-26', ratePolicyRowId: 2, daPercent: 50, amount: 350 })]) })
})