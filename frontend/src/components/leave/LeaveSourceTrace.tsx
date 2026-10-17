import { leaveSourceTrace } from '../../lib/serviceBookEvent'
import type { ServiceBookEventResponse } from '../../types/api'

/** Leave/financial source chain of a Service Book entry (read-only; the Service Book stays the single storage - this only renders its trace columns). */
export function LeaveSourceTrace({ event }: { event: ServiceBookEventResponse }) {
  const trace = leaveSourceTrace(event)
  if (!trace) return null
  return (
    <p className="mt-1 text-xs text-slate-500" data-testid="leave-source-trace">
      <span className="font-medium text-slate-600">Leave source:</span> {trace.source}
      {trace.steps.map((s) => <span key={s}> → {s}</span>)}
      {trace.financialOnly && <span className="ml-1 rounded bg-slate-100 px-1.5 py-0.5 text-[10px] font-medium text-slate-600">FINANCIAL ONLY - no leave debit</span>}
    </p>
  )
}
