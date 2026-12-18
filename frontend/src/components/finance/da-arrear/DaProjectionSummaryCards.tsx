import { Badge, Card } from '../../common/ui'
import type { IdaProjectionEmployeeResponse, IdaProjectionSummaryResponse } from '../../../types/api'

function formatInr(value: number): string {
  return `₹${value.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`
}

function sumBy(employees: IdaProjectionEmployeeResponse[], selector: (e: IdaProjectionEmployeeResponse) => number): number {
  return employees.reduce((total, e) => total + selector(e), 0)
}

function Kpi({ label, value, tone }: { label: string; value: string; tone?: 'success' | 'warning' }) {
  return (
    <div className="rounded-lg border border-slate-200 p-3">
      <p className="text-xs text-slate-400">{label}</p>
      <p className={`mt-1 text-xl font-semibold tabular-nums ${tone === 'success' ? 'text-emerald-700' : tone === 'warning' ? 'text-amber-700' : 'text-slate-800'}`}>
        {value}
      </p>
    </div>
  )
}

export function DaProjectionSummaryCards({
  batch,
  employees,
}: {
  batch: IdaProjectionSummaryResponse
  employees: IdaProjectionEmployeeResponse[]
}) {
  const totalTransport = sumBy(employees, (e) => e.totalTransportArrear ?? 0)
  const totalArrDa = sumBy(employees, (e) => e.totalGrossArrears)
  const totalJcpf = sumBy(employees, (e) => e.totalEmployerJcpfArrear)
  const totalJNps = sumBy(employees, (e) => e.totalEmployerNpsArrear)
  const totalEncashmentArrear = sumBy(employees, (e) => e.totalLeaveEncashmentArrear)

  const allowanceArrear = totalArrDa + totalTransport
  const statutoryArrear = totalJcpf + totalJNps
  const total = allowanceArrear + statutoryArrear + totalEncashmentArrear

  return (
    <Card className="mb-6">
      <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-sm font-semibold text-slate-700">
          Projection #{batch.projectionCode} · {batch.scaleType} {batch.oldDaRate.toFixed(2)}% → {batch.newDaRate.toFixed(2)}%
        </h2>
        <Badge tone={batch.status === 'ORDER_COMMITTED' ? 'success' : 'neutral'}>{batch.status.replace('_', ' ')}</Badge>
      </div>

      <p className="mb-3 text-xs text-slate-500">{batch.totalActiveEmployees.toLocaleString('en-IN')} employees · Employer financial involvement</p>
      <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        <Kpi label="Allowance Arrear (DA + TA)" value={formatInr(allowanceArrear)} />
        <Kpi label="Statutory Arrear (JCPF + J_NPS)" value={formatInr(statutoryArrear)} />
        <Kpi label="Encashment" value={formatInr(totalEncashmentArrear)} />
        <Kpi label="Total" value={formatInr(total)} tone="warning" />
      </div>
    </Card>
  )
}
