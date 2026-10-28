import { Download, Loader2, Play, Send } from 'lucide-react'
import { Badge, Card, SecondaryButton } from '../../components/common/ui'
import type { PayrollBatchResponse } from '../../types/api'

const STATUS_TONE: Record<string, 'neutral' | 'success' | 'brand' | 'warning' | 'danger'> = {
  DRAFT: 'neutral',
  CALCULATED: 'brand',
  HR_FINALIZED: 'warning',
  FINANCE_APPROVED: 'warning',
  DISBURSED: 'success',
  REJECTED_TO_HR: 'danger',
  CANCELLED: 'danger',
}

interface PayrollBatchCardProps {
  batch: PayrollBatchResponse
  selected: boolean
  onSelect: () => void
  onCompute: () => void
  onFinalize: () => void
  onOpenReports: () => void
  computing: boolean
  finalizing: boolean
}

/**
 * One payroll batch summary card - action buttons each stop propagation so clicking one doesn't also
 * re-trigger onSelect(). Disbursement is NOT an action here any more - once FINANCE_APPROVED, each
 * employee's net pay is paid and reconciled in the Payments & Remittance Workspace, and the batch
 * moves to DISBURSED automatically once every one of them is confirmed paid there.
 */
export function PayrollBatchCard({
  batch, selected, onSelect, onCompute, onFinalize, onOpenReports, computing, finalizing,
}: PayrollBatchCardProps) {
  return (
    <Card className={`cursor-pointer transition-shadow hover:shadow-md ${selected ? 'ring-2 ring-brand-forest' : ''}`}>
      <div onClick={onSelect}>
        <div className="flex items-center justify-between">
          <p className="font-medium text-slate-800">
            {batch.salYear}-{String(batch.salMonth).padStart(2, '0')} (Batch #{batch.id}) · {batch.batchNo}
          </p>
          <Badge tone={STATUS_TONE[batch.status] ?? 'neutral'}>{batch.status}</Badge>
        </div>
        <p className="text-xs text-slate-400">
          {batch.batchType} · {batch.totalEmployees} employees · Net ₹{batch.totalNet.toFixed(2)}
        </p>
      </div>
      {/* stopPropagation here (not just relying on the buttons being outside the onClick div above) is
          defense-in-depth against a future layout change nesting this row inside that div. */}
      <div className="mt-3 flex flex-wrap gap-2" onClick={(e) => e.stopPropagation()}>
        {(batch.status === 'DRAFT' || batch.status === 'CALCULATED') && (
          <SecondaryButton onClick={onCompute} disabled={computing}>
            {computing ? <Loader2 size={14} className="animate-spin" /> : <Play size={14} />}
            Compute
          </SecondaryButton>
        )}
        {batch.status === 'CALCULATED' && (
          <SecondaryButton onClick={onFinalize} disabled={finalizing}>
            {finalizing ? <Loader2 size={14} className="animate-spin" /> : <Send size={14} />}
            Finalize
          </SecondaryButton>
        )}
        {batch.status === 'FINANCE_APPROVED' && (
          <a
            href="/remittance-workspace?tab=ready"
            onClick={(e) => e.stopPropagation()}
            className="inline-flex items-center gap-2 rounded-md border border-slate-300 bg-white px-4 py-2 text-sm font-medium text-slate-700 shadow-sm transition-colors hover:bg-slate-50"
          >
            <Send size={14} /> Pay in Remittance Workspace
          </a>
        )}
        <SecondaryButton onClick={onOpenReports}>
          <Download size={14} /> Reports
        </SecondaryButton>
      </div>
    </Card>
  )
}
