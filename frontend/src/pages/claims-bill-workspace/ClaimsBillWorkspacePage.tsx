import { Link } from 'react-router-dom'
import { Banknote, ClipboardCheck, FileSignature, Gavel, TrendingUp } from 'lucide-react'
import { Card, PageHeader } from '../../components/common/ui'

/**
 * Employee Claims & Bill Workspace landing page - the Bill Section's execution surface. Purely a
 * navigation aggregator (same pattern as PimsCommandCentrePage): every tile links to its own
 * independently-routed, independently-permission-gated page. This page never itself performs
 * claim verification, claim approval, financial approval, or disbursement authorization - those
 * stay on each module's own page / on Finance's own supplementary-bill actions.
 */
const TILES = [
  { to: '/claims-bill-workspace/payroll-batches', label: 'Payroll Batch Initiation', icon: Banknote, description: 'Guided hand-off: readiness → bill preparation → HR finalisation, then Finance approval and disbursement.' },
  { to: '/claims-bill-workspace/payroll-readiness', label: 'Payroll Readiness', icon: ClipboardCheck, description: 'Blockers, warnings, and ready-to-pay counts before calculating a batch.' },
  { to: '/claims-bill-workspace/payment-ready', label: 'Payment-Ready Inbox', icon: FileSignature, description: 'Financially-approved CEA / Leave Encashment / TA-DA / Medical items, ready for a batch or supplementary bill.' },
  { to: '/claims-bill-workspace/arrears', label: 'Arrear Bill Ledger', icon: TrendingUp, description: 'Pay-fixation, promotion, increment, pay-revision, and attendance/LWP-correction arrears - manual-entry maker-checker ledger.' },
  { to: '/admin/payroll/masters', label: 'Payroll Masters & Compliance', icon: Gavel, description: 'DA Rate Manager, salary/statutory heads, HRA & transport rates, P-Tax slabs, NPS declarations.' },
]

export function ClaimsBillWorkspacePage() {
  return (
    <div>
      <PageHeader
        title="Employee Claims & Bill Workspace"
        description="Bill Section execution workspace: payment-ready items only. Claim verification/approval stays with HR/Pers; financial approval and disbursement stay with Finance."
      />
      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
        {TILES.map((tile) => (
          <Link key={tile.to} to={tile.to} className="block">
            <Card className="h-full transition-shadow hover:shadow-md">
              <tile.icon className="mb-2 text-brand-forest" size={22} />
              <h2 className="text-sm font-semibold text-slate-800">{tile.label}</h2>
              <p className="mt-1 text-xs text-slate-500">{tile.description}</p>
            </Card>
          </Link>
        ))}
      </div>
    </div>
  )
}
