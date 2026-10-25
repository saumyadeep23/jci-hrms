import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { AlertTriangle, CheckCircle2, Info, MinusCircle } from 'lucide-react'
import { apiClient } from '../../api/client'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton } from '../../components/common/ui'
import type { PayrollReadinessResponse, ReadinessItem, ReadinessStatus } from '../../types/api'

const SECTIONS: { status: ReadinessStatus; title: string; icon: typeof AlertTriangle; tone: 'danger' | 'warning' | 'success' | 'neutral'; emptyMessage: string }[] = [
  { status: 'BLOCKER', title: 'Blockers', icon: AlertTriangle, tone: 'danger', emptyMessage: 'No blockers.' },
  { status: 'WARNING', title: 'Warnings', icon: Info, tone: 'warning', emptyMessage: 'No warnings.' },
  { status: 'READY', title: 'Ready', icon: CheckCircle2, tone: 'success', emptyMessage: 'Nothing is payment-ready yet for this cycle.' },
  { status: 'NOT_APPLICABLE', title: 'Not Applicable', icon: MinusCircle, tone: 'neutral', emptyMessage: 'Nothing checked resolved to "not applicable" for this cycle.' },
]

/**
 * Interactive pre-calculation readiness checklist (Employee Claims & Bill Workspace). "Proceed to
 * Bill Preparation" is disabled only for a genuine Blocker. `showHeader` defaults to true for the
 * standalone route; the Payroll Workspace's embedded Payroll Readiness tab passes `showHeader={false}`
 * so its own PageHeader isn't duplicated inside the workspace's already-titled tab.
 */
export function PayrollReadinessPage({ showHeader = true }: { showHeader?: boolean } = {}) {
  const now = new Date()
  const [cycleYear, setCycleYear] = useState(now.getFullYear())
  const [cycleMonth, setCycleMonth] = useState(now.getMonth() + 1)

  const { data, isLoading, isError, refetch } = useQuery({
    queryKey: ['payroll-readiness', cycleYear, cycleMonth],
    queryFn: async () =>
      (await apiClient.get<PayrollReadinessResponse>('/v1/claims-bill/payroll-readiness', { params: { cycleYear, cycleMonth } })).data,
  })

  return (
    <div>
      {showHeader && (
        <PageHeader title="Payroll Readiness" description="The authoritative pre-calculation checklist before a salary batch is prepared for this cycle." />
      )}

      <Card className="mb-6">
        <div className="flex flex-wrap items-end gap-3">
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Cycle Year</label>
            <input type="number" value={cycleYear} onChange={(e) => setCycleYear(Number(e.target.value))} className="w-28 rounded-md border border-slate-300 px-3 py-2 text-sm" />
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Cycle Month</label>
            <input type="number" min={1} max={12} value={cycleMonth} onChange={(e) => setCycleMonth(Number(e.target.value))} className="w-20 rounded-md border border-slate-300 px-3 py-2 text-sm" />
          </div>
          <PrimaryButton onClick={() => void refetch()}>Check Readiness</PrimaryButton>
        </div>
      </Card>

      {isLoading && <LoadingState />}
      {isError && <ErrorState message="Could not load payroll readiness." />}

      {data && (
        <div className="space-y-6">
          <Card>
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-semibold text-slate-700">Calculation Gate</h2>
              <Badge tone={data.calculationAllowed ? 'success' : 'danger'}>
                {data.calculationAllowed ? 'Calculation Allowed' : 'Blocked'}
              </Badge>
            </div>
            {data.calculationAllowed ? (
              <Link
                to={`/claims-bill-workspace/payroll-batches?cycleYear=${data.cycleYear}&cycleMonth=${data.cycleMonth}`}
                className="mt-3 inline-flex items-center gap-2 rounded-md bg-brand-forest px-4 py-2 text-sm font-medium text-white shadow-sm hover:bg-brand-forest-dark"
              >
                Proceed to Bill Preparation
              </Link>
            ) : (
              <p className="mt-2 text-xs text-slate-500">Resolve every blocker below before this batch can be calculated.</p>
            )}
          </Card>

          {SECTIONS.map((section) => (
            <ReadinessSection
              key={section.status}
              title={section.title}
              icon={section.icon}
              tone={section.tone}
              items={data.items.filter((item) => item.status === section.status)}
              emptyMessage={section.emptyMessage}
            />
          ))}
        </div>
      )}
    </div>
  )
}

function ReadinessSection({
  title,
  icon: Icon,
  tone,
  items,
  emptyMessage,
}: {
  title: string
  icon: typeof AlertTriangle
  tone: 'danger' | 'warning' | 'success' | 'neutral'
  items: ReadinessItem[]
  emptyMessage: string
}) {
  return (
    <Card>
      <h2 className="mb-3 flex items-center gap-2 text-sm font-semibold text-slate-700">
        <Icon size={16} /> {title} ({items.length})
      </h2>
      {items.length === 0 ? (
        <EmptyState message={emptyMessage} />
      ) : (
        <ul className="space-y-2">
          {items.map((item) => (
            <li key={item.code} className="rounded-lg border border-slate-100 p-3 text-sm">
              <div className="flex items-start justify-between gap-3">
                <div>
                  <p className="text-[11px] font-semibold uppercase tracking-wide text-slate-400">{item.category}</p>
                  <p className="font-medium text-slate-700">{item.label}</p>
                  <p className="mt-1 text-xs text-slate-500">{item.detail}</p>
                  <div className="mt-1 flex gap-3 text-xs text-slate-500">
                    {item.affectedEmployeeCount != null && <span>{item.affectedEmployeeCount} employee(s)</span>}
                    {item.expectedTotal != null && <span>₹{item.expectedTotal.toFixed(2)}</span>}
                  </div>
                </div>
                <div className="flex flex-shrink-0 items-center gap-2">
                  <Badge tone={tone}>{title}</Badge>
                  {item.drillDownUrl && (
                    <Link to={item.drillDownUrl} className="text-xs font-medium text-brand-forest underline">
                      View
                    </Link>
                  )}
                </div>
              </div>
            </li>
          ))}
        </ul>
      )}
    </Card>
  )
}
