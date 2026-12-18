import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { TravelClaimFinanceSanctionModal, FINANCE_DECLARATION } from './TravelClaimFinanceSanctionModal'
import type { HrAssessment } from './TravelClaimHrAssessmentModal'
import type { TravelClaimFinanceWorkspaceItem } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))
const base='/v1/travel-claims/finance/10'
const hr: HrAssessment = { snapshotVersion: 7, assessedAt: '2026-12-03T06:00:00Z', remarks: 'HR checked',
  totals: { claimedTotal: 2160, recommendedTotal: 1700, advance: 0, netRecommended: 1700 }, lines: [
    { key: 'LEG:7', component: 'JOURNEY', itemId: 7, date: '2026-11-27', description: 'Leg 7: Taxi', claimedAmount: 400, ceilingAmount: 240, defaultAmount: 240, recommendedAmount: 240, remarks: 'Restricted to mileage ceiling', daPercent: null, maxDaPercent: null, rateOptions: [], ratePolicyRowId: null, selectedRate: null },
    { key: 'STAY:12', component: 'ACCOMMODATION', itemId: 12, date: '2026-11-26', description: 'Stay 1: Hotel', claimedAmount: 1200, ceilingAmount: 1000, defaultAmount: 1000, recommendedAmount: 900, remarks: 'Verified room rent', daPercent: null, maxDaPercent: null, rateOptions: [], ratePolicyRowId: null, selectedRate: null },
    { key: 'DA:2026-11-26', component: 'DA', itemId: null, date: '2026-11-26', description: 'DA - 26 Nov', claimedAmount: 560, ceilingAmount: 560, defaultAmount: 560, recommendedAmount: 560, remarks: null, daPercent: 100, maxDaPercent: 100, rateOptions: [], ratePolicyRowId: 1, selectedRate: 560 },
  ] }
const item={ claimId: 10, claimRef: 'TADA/10', employeeName: 'Employee', employeeCode: 'EMP-1', status: 'HR_APPROVED', financeBillStatus: 'PENDING_EXAMINATION' } as TravelClaimFinanceWorkspaceItem
beforeEach(() => { vi.clearAllMocks(); URL.createObjectURL=vi.fn(()=>'blob:evidence'); URL.revokeObjectURL=vi.fn() })
function render(routes: Parameters<typeof mockApi>[0] = {}, overrides: Partial<TravelClaimFinanceWorkspaceItem> = {}) {
  mockApi({ 'GET /v1/travel-claims/hr/claims/10/hr-assessment': hr,
    [`GET ${base}/actual-road-options`]: [{ legId: 7, sequenceNo: 7, vehicleType: 'TAXI', ceilingAmount: 240, baselineAmount: 240, claimedAmount: 400, requested: true, billProvided: true }],
    [`GET ${base}/documents/20/view`]: new Blob(['pdf'], { type:'application/pdf' }),
    [`GET ${base}/documents`]: [{ id:20, claimId:10, category:'ROAD_TICKET', legId:7, legSequenceNo:7, stayId:null, originalFilename:'taxi.pdf', mimeType:'application/pdf' }],
    [`POST ${base}/sanction`]: {}, [`POST ${base}/return-to-hr`]: {}, ...routes })
  return renderWithProviders(<TravelClaimFinanceSanctionModal item={{ ...item, ...overrides }} canReturn onClose={vi.fn()} />)
}
describe('Finance line-wise sanction with in-panel evidence', () => {
  it('requires the declaration and clears it whenever a line changes', async () => {
    const user=userEvent.setup(); render()
    expect(await screen.findByLabelText('Sanctioned amount LEG:7')).toHaveValue(240)
    expect(screen.getByRole('button',{name:'Submit Finance sanction'})).toBeDisabled()
    await user.click(screen.getByLabelText(FINANCE_DECLARATION))
    expect(screen.getByRole('button',{name:'Submit Finance sanction'})).toBeEnabled()
    await user.clear(screen.getByLabelText('Sanctioned amount LEG:7'))
    await user.type(screen.getByLabelText('Sanctioned amount LEG:7'),'200')
    expect(screen.getByLabelText(FINANCE_DECLARATION)).not.toBeChecked()
    expect(screen.getByRole('button',{name:'Submit Finance sanction'})).toBeDisabled()
  })
  it('requires remarks for a difference from claimed and submits all line decisions', async () => {
    const user=userEvent.setup(); render()
    const amount=await screen.findByLabelText('Sanctioned amount DA:2026-11-26')
    await user.clear(amount); await user.type(amount,'280')
    await user.click(screen.getByLabelText(FINANCE_DECLARATION))
    expect(screen.getByRole('button',{name:'Submit Finance sanction'})).toBeDisabled()
    await user.type(screen.getByLabelText('Sanction remarks DA:2026-11-26'),'Meals arranged by office')
    await user.click(screen.getByLabelText(FINANCE_DECLARATION))
    await user.click(screen.getByRole('button',{name:'Submit Finance sanction'}))
    await waitFor(()=>expect(apiClient.post).toHaveBeenCalledWith(`${base}/sanction`,expect.objectContaining({checkedAndFoundCorrect:true, snapshotVersion:7,
      lines:expect.arrayContaining([expect.objectContaining({key:'DA:2026-11-26',amount:280,remarks:'Meals arranged by office'})])})))
    expect(vi.mocked(apiClient.post).mock.calls[0][1]).not.toHaveProperty('approvedNetClaim')
  })
  it('opens linked evidence alongside without using a download endpoint and revokes its blob on unmount', async () => {
    const user=userEvent.setup(); const rendered=render()
    await user.click(await screen.findByRole('button',{name:'View evidence: taxi.pdf'}))
    expect(await screen.findByTitle('Supporting document preview')).toHaveAttribute('src','blob:evidence#toolbar=0&navpanes=0')
    expect(apiClient.get).toHaveBeenCalledWith(`${base}/documents/20/view`,{responseType:'blob'})
    expect(screen.queryByRole('link',{name:/download/i})).toBeNull()
    rendered.unmount(); expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:evidence')
  })
  it('can return to HR without the declaration but never without comments', async () => {
    const user=userEvent.setup(); render()
    await screen.findByLabelText('Sanctioned amount LEG:7')
    expect(screen.getByRole('button',{name:'Return to HR with comments'})).toBeDisabled()
    await user.type(screen.getByLabelText('Comments for return to HR'),'Hotel invoice requires clarification')
    await user.click(screen.getByRole('button',{name:'Return to HR with comments'}))
    await waitFor(()=>expect(apiClient.post).toHaveBeenCalledWith(`${base}/return-to-hr`,{reason:'Hotel invoice requires clarification'}))
    expect(screen.getByLabelText(FINANCE_DECLARATION)).not.toBeChecked()
  })
  it('requires an explicit supported actual-fare decision before increasing a Taxi amount above its ceiling', async () => {
    const user=userEvent.setup(); render()
    const amount=await screen.findByLabelText('Sanctioned amount LEG:7')
    await user.clear(amount); await user.type(amount,'400')
    await user.click(screen.getByLabelText(FINANCE_DECLARATION))
    expect(screen.getByRole('button',{name:'Submit Finance sanction'})).toBeDisabled()
    await user.click(screen.getByLabelText('Sanction actual fare LEG:7'))
    await user.type(screen.getByLabelText('Sanction remarks LEG:7'),'Actual supported taxi fare sanctioned')
    await user.click(screen.getByLabelText(FINANCE_DECLARATION))
    expect(screen.getByRole('button',{name:'Submit Finance sanction'})).toBeEnabled()
  })
  it('blocks sanction when supporting document metadata cannot be loaded', async () => {
    const user=userEvent.setup(); render({[`GET ${base}/documents`]:new Error('evidence unavailable')})
    await screen.findByLabelText('Sanctioned amount LEG:7')
    await user.click(screen.getByLabelText(FINANCE_DECLARATION))
    expect(screen.getByRole('button',{name:'Submit Finance sanction'})).toBeDisabled()
  })
  it('shows recorded sanctions and declaration read-only after Finance sanction', async () => {
    render({ [`GET ${base}/sanction-detail`]: {
      lines: [{ key: 'LEG:7', sanctionedAmount: 180, remarks: 'Verified distance', actualFareSanctioned: false },
        { key: 'STAY:12', sanctionedAmount: 850, remarks: 'Verified invoice', actualFareSanctioned: false },
        { key: 'DA:2026-11-26', sanctionedAmount: 560, remarks: null, actualFareSanctioned: false }],
      deductionAmount: 0, deductionReason: null, remarks: 'Sanctioned', netPayable: 1590, checkedAt: '2026-12-03T07:00:00Z',
    } }, { status: 'FINANCIALLY_APPROVED', financeBillStatus: 'APPROVED' })
    expect(await screen.findByLabelText('Sanctioned amount LEG:7')).toHaveValue(180)
    expect(screen.getByLabelText('Sanctioned amount LEG:7')).toBeDisabled()
    expect(screen.getByLabelText(FINANCE_DECLARATION)).toBeChecked()
    expect(screen.getByLabelText(FINANCE_DECLARATION)).toBeDisabled()
    expect(screen.queryByRole('button', { name: 'Submit Finance sanction' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Return to HR with comments' })).toBeNull()
  })

})
