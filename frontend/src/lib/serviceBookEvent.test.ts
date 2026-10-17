import { describe, expect, it } from 'vitest'
import { isCorrectionEvent, leaveSourceTrace, serviceBookEventTitle } from './serviceBookEvent'

const none = { leaveLedgerEntryId: null, leaveFinancialEventId: null, leaveRevisionId: null }

describe('Service Book Leave entries (Gate C): source labels, titles, corrections', () => {
  it('labels a leave-application entry and its cancellation by the business reference LV-n, never as an encashment', () => {
    expect(leaveSourceTrace({ leaveSourceType: 'LEAVE_APPLICATION', leaveSourceId: 12, ...none })!.source).toBe('Leave application LV-12')
    expect(leaveSourceTrace({ leaveSourceType: 'LEAVE_APPLICATION_CANCEL', leaveSourceId: 12, ...none })!.source).toBe('Cancellation of leave application LV-12')
  })
  it('labels the compensating entries of a reversed encashment / terminal settlement and keeps the ledger step', () => {
    const inService = leaveSourceTrace({ leaveSourceType: 'IN_SERVICE_EL_ENCASHMENT_REVERSAL', leaveSourceId: 7, leaveLedgerEntryId: 55, leaveFinancialEventId: 9, leaveRevisionId: null })!
    expect(inService.source).toBe('Reversal of in-service EL encashment ELE-7')
    expect(inService.steps).toEqual(['Statutory ledger entry #55', 'Payable #9'])
    expect(inService.financialOnly).toBe(false)
    expect(leaveSourceTrace({ leaveSourceType: 'TERMINAL_LEAVE_ENCASHMENT_REVERSAL', leaveSourceId: 3, ...none })!.source).toBe('Reversal of terminal leave settlement TSE-3')
  })
  it('falls back to a neutral label for an unknown source type instead of mislabelling it', () => {
    expect(leaveSourceTrace({ leaveSourceType: 'SOMETHING_NEW', leaveSourceId: 4, ...none })!.source).toBe('something new #4')
  })
  it('titles the leave, cancellation and reversal entries readably and flags the corrections', () => {
    expect(serviceBookEventTitle({ eventType: 'EOL_LWP', daysEncashed: null })).toBe('EOL LWP')
    expect(serviceBookEventTitle({ eventType: 'EARNED_LEAVE_ENCASHABLE_REVERSED', daysEncashed: null })).toBe('Earned Leave Encashment Reversed')
    expect(serviceBookEventTitle({ eventType: 'EARNED_LEAVE_ENCASHABLE', daysEncashed: 15 })).toBe('15 Days Earned Leave Encashment')
    expect(isCorrectionEvent('EOL_LWP_CANCELLED')).toBe(true)
    expect(isCorrectionEvent('EARNED_LEAVE_ENCASHABLE_REVERSED')).toBe(true)
    expect(isCorrectionEvent('EOL_LWP')).toBe(false)
  })
})

describe('leaveSourceTrace (Service Book -> Leave source chain)', () => {
  it('returns null for a non-Leave Service Book entry', () => {
    expect(leaveSourceTrace({ leaveSourceType: null, leaveSourceId: null, leaveLedgerEntryId: null, leaveFinancialEventId: null, leaveRevisionId: null })).toBeNull()
  })
  it('renders an original in-service encashment as business references: ELE id -> ledger entry -> payable', () => {
    const t = leaveSourceTrace({ leaveSourceType: 'IN_SERVICE_EL_ENCASHMENT', leaveSourceId: 12, leaveLedgerEntryId: 700, leaveFinancialEventId: 800, leaveRevisionId: null })!
    expect(t.source).toBe('In-service EL encashment ELE-12')
    expect(t.steps).toEqual(['Statutory ledger entry #700', 'Payable #800'])
    expect(t.financialOnly).toBe(false)
  })
  it('marks an arrear entry FINANCIAL ONLY and never shows a ledger step for it', () => {
    const t = leaveSourceTrace({ leaveSourceType: 'TERMINAL_LEAVE_ENCASHMENT', leaveSourceId: 4, leaveLedgerEntryId: null, leaveFinancialEventId: 9, leaveRevisionId: 33 })!
    expect(t.source).toBe('Terminal leave settlement TSE-4')
    expect(t.financialOnly).toBe(true)
    expect(t.steps.join(' ')).toContain('revision #33')
    expect(t.steps.join(' ')).not.toContain('ledger')
  })
})
