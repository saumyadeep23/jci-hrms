import { AlertTriangle, CheckCircle2, Clock, MinusCircle } from 'lucide-react'
import type { CpfLoanRecoveryStatus } from '../../../../types/api'
import { Badge } from '../../../../components/common/ui'
import { RECOVERY_STATUS_LABELS, recoveryStatusTone } from './cpfLoanUtils'

const ICONS: Record<CpfLoanRecoveryStatus, typeof CheckCircle2> = {
  NOT_APPLICABLE: MinusCircle,
  RECOVERED: CheckCircle2,
  CURRENT: CheckCircle2,
  DUE_THIS_MONTH: Clock,
  OVERDUE: AlertTriangle,
  RECONCILIATION_REQUIRED: AlertTriangle,
}

/** Never colour alone - every recovery status badge always carries its own text label too (icon + word), not just a colour. */
export function CpfRecoveryStatusBadge({ status }: { status: CpfLoanRecoveryStatus }) {
  const Icon = ICONS[status]
  return (
    <Badge tone={recoveryStatusTone(status)} className="inline-flex items-center gap-1">
      <Icon size={12} /> {RECOVERY_STATUS_LABELS[status]}
    </Badge>
  )
}
