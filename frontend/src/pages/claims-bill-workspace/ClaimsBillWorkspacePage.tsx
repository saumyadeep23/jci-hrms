import { useAuth } from '../../auth/AuthContext'
import { Link } from 'react-router-dom'
import { Banknote, ClipboardCheck, FileSignature, Gavel, GraduationCap, LayoutDashboard, TrendingUp } from 'lucide-react'
import { Card, PageHeader } from '../../components/common/ui'

/**
 * Employee Claims & Bill Workspace landing page - the Bill Section's execution surface. Purely a
 * navigation aggregator (same pattern as PimsCommandCentrePage): every tile links to its own
 * independently-routed, independently-permission-gated page. This page never itself performs
 * claim verification, claim approval, financial approval, or disbursement authorization - those
 * stay on each module's own page / on Finance's own supplementary-bill actions.
 *
 * The Payroll Workspace tile is the new unified, tabbed home for the payroll cycle (Dashboard,
 * Readiness, Batch Initiation, Review & Edit, HR Finalisation, Salary Register, Reports &
 * Distribution, TDS, Finance Disbursal, Payroll Masters, History & Audit) - it embeds the Payroll
 * Readiness/Batch Initiation/Payroll Masters pages rather than replacing them, so the standalone
 * tiles below stay available for anyone who already has them bookmarked.
 */
const TILES = [
  { to: '/claims-bill-workspace/payroll-workspace', label: 'Payroll Workspace', icon: LayoutDashboard, description: 'The unified, guided payroll cycle home: readiness, preparation, review, finalisation, disbursal, reporting, and audit - all in one place.' },
  { to: '/claims-bill-workspace/payroll-batches', label: 'Payroll Batch Initiation', icon: Banknote, description: 'Guided hand-off: readiness → bill preparation → HR finalisation, then Finance approval and disbursement.' },
  { to: '/claims-bill-workspace/payroll-readiness', label: 'Payroll Readiness', icon: ClipboardCheck, description: 'Blockers, warnings, and ready-to-pay counts before calculating a batch.' },
  { to: '/claims-bill-workspace/payment-ready', label: 'Payment-Ready Inbox', icon: FileSignature, description: 'Financially-approved CEA / Leave Encashment / TA-DA / Medical items, ready for a batch or supplementary bill.' },
  { to: '/claims-bill-workspace/arrears', label: 'Arrear Bill Ledger', icon: TrendingUp, description: 'Pay-fixation, promotion, increment, pay-revision, and attendance/LWP-correction arrears - manual-entry maker-checker ledger.' },
  { to: '/admin/payroll/masters', label: 'Payroll Masters & Compliance', icon: Gavel, description: 'DA Rate Manager, salary/statutory heads, HRA & transport rates, P-Tax slabs, NPS declarations.' },
]

export function ClaimsBillWorkspacePage() {
  const { hasRole } = useAuth()
  return (
    <div>
      <PageHeader
        title="Employee Claims & Bill Workspace"
        description="Bill Section execution workspace: payment-ready items only. Claim verification/approval stays with HR/Pers; financial approval and disbursement stay with Finance."
      />
      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
        {hasRole('HR_ADMIN', 'FINANCE_ADMIN') && (
          <Link to="/claims-bill-workspace/cea" className="block">
            <Card className="h-full transition-shadow hover:shadow-md">
              <GraduationCap className="mb-2 text-brand-forest" size={22} />
              <h2 className="text-sm font-semibold text-slate-800">Children Education Allowance</h2>
              <p className="mt-1 text-xs text-slate-500">Verify education and hostel subsidy claims, pass bills, and review claim history.</p>
            </Card>
          </Link>
        )}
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
