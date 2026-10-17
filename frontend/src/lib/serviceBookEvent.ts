import type { ServiceBookEventResponse } from '../types/api'

/** 15 -> "15", 15.5 -> "15.5", 15.25 -> "15.25" - trims the trailing zeros a raw decimal(5,2) carries without losing a genuine fraction. */
function formatDays(value: number): string {
  return Number.isInteger(value) ? String(value) : String(Number(value.toFixed(2)))
}

/** Dynamic "{days} Days Earned Leave Encashment" badge title for an EL encashment service-book event (sanction or arrear clearance); every other event type keeps its plain event-type label. Shared by ServiceBookPage.tsx (/service-book) and ServiceBookTab.tsx (employee directory modal) so the two views can never drift apart. */
export function serviceBookEventTitle(event: Pick<ServiceBookEventResponse, 'eventType' | 'daysEncashed'>): string {
  if (event.eventType === 'EARNED_LEAVE_ENCASHABLE' && event.daysEncashed != null) {
    return `${formatDays(event.daysEncashed)} Days Earned Leave Encashment`
  }
  if (event.eventType === 'EARNED_LEAVE_ENCASHABLE_REVERSED') return 'Earned Leave Encashment Reversed'
  return event.eventType.replace(/_/g, ' ')
}

/** Compensating entries (a cancelled leave, a reversed encashment): the original entry stays in the timeline, this one records the correction. */
export function isCorrectionEvent(eventType: string): boolean {
  return eventType.endsWith('_CANCELLED') || eventType.endsWith('_REVERSED')
}

/**
 * Business-readable chain for a Service Book entry that the Leave/financial engine wrote (V109 trace columns returned by the accepted backend):
 * Leave source -> statutory ledger entry -> payable -> arrear revision. Returns null for every entry with no Leave source (all legacy / non-leave events).
 * An arrear entry (revisionId set) is explicitly financial only: it never carries a ledger entry, so it cannot read as another Leave debit.
 */
export interface LeaveSourceTraceView { source: string; steps: string[]; financialOnly: boolean }
export function leaveSourceTrace(event: Pick<ServiceBookEventResponse, 'leaveSourceType' | 'leaveSourceId' | 'leaveLedgerEntryId' | 'leaveFinancialEventId' | 'leaveRevisionId'>): LeaveSourceTraceView | null {
  if (!event.leaveSourceType || event.leaveSourceId == null) return null
  const id = event.leaveSourceId
  const sourceLabels: Record<string, string> = {
    LEAVE_APPLICATION: `Leave application LV-${id}`,
    LEAVE_APPLICATION_CANCEL: `Cancellation of leave application LV-${id}`,
    IN_SERVICE_EL_ENCASHMENT: `In-service EL encashment ELE-${id}`,
    IN_SERVICE_EL_ENCASHMENT_REVERSAL: `Reversal of in-service EL encashment ELE-${id}`,
    TERMINAL_LEAVE_ENCASHMENT: `Terminal leave settlement TSE-${id}`,
    TERMINAL_LEAVE_ENCASHMENT_REVERSAL: `Reversal of terminal leave settlement TSE-${id}`,
  }
  const source = sourceLabels[event.leaveSourceType] ?? `${event.leaveSourceType.replace(/_/g, ' ').toLowerCase()} #${id}`
  const steps: string[] = []
  if (event.leaveLedgerEntryId != null) steps.push(`Statutory ledger entry #${event.leaveLedgerEntryId}`)
  if (event.leaveRevisionId != null) steps.push(`Retrospective pay arrear (revision #${event.leaveRevisionId})`)
  if (event.leaveFinancialEventId != null) steps.push(`Payable #${event.leaveFinancialEventId}`)
  return { source, steps, financialOnly: event.leaveRevisionId != null }
}
