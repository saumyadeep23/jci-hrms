import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { describeApiError } from '../../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState } from '../../../components/common/ui'
import { useTdsWorkspace } from '../TdsWorkspaceContext'
import type { DeclarationComplianceBucket, DeclarationComplianceResponse } from '../types'

function StatCard({ label, value }: { label: string; value: number }) {
  return (
    <div className="rounded-lg border border-slate-200 bg-white p-3">
      <p className="text-2xl font-bold text-slate-800">{value}</p>
      <p className="mt-0.5 text-xs text-slate-500">{label}</p>
    </div>
  )
}

function bucketBadge(bucket: DeclarationComplianceBucket) {
  switch (bucket) {
    case 'OLD': return <Badge tone="neutral">OLD</Badge>
    case 'SUBMITTED_NEW': return <Badge tone="success">Submitted NEW</Badge>
    case 'PENDING': return <Badge tone="warning">Pending</Badge>
    case 'DEFAULTED_NEW': return <Badge tone="danger">Defaulted NEW</Badge>
  }
}

/**
 * HR/Finance read-only compliance view - distinguishes an employee's actual submitted NEW election
 * from the implicit NEW default applied after the declaration deadline passes with no submission.
 * The list itself is already scoped server-side (RbacSecurity.resolveScopedAccess), so what's shown
 * here is exactly what the signed-in HR_ADMIN/HR_ADMIN_BILL/FIN_* account is authorised to see.
 */
export function EmployeeDeclarationsTab() {
  const { selection, setSelection } = useTdsWorkspace()

  const complianceQuery = useQuery({
    queryKey: ['tds-workspace-declaration-compliance', selection.financialYear],
    queryFn: async () =>
      (await apiClient.get<DeclarationComplianceResponse>('/v1/tds-workspace/declarations/compliance', { params: { financialYear: selection.financialYear } })).data,
  })

  return (
    <div className="space-y-6">
      <Card>
        <label htmlFor="declarations-financial-year" className="mb-1 block text-xs font-medium text-slate-600">Financial Year</label>
        <input
          id="declarations-financial-year"
          type="text"
          value={selection.financialYear}
          onChange={(e) => setSelection({ financialYear: e.target.value })}
          placeholder="2026-2027"
          className="w-32 rounded-md border border-slate-300 px-3 py-2 text-sm"
        />
      </Card>

      {complianceQuery.isLoading && <LoadingState label="Loading declaration compliance..." />}
      {complianceQuery.isError && <ErrorState message={describeApiError(complianceQuery.error, 'Could not load declaration compliance.')} retry={complianceQuery.refetch} />}

      {complianceQuery.data && (
        <>
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
            <StatCard label="OLD regime" value={complianceQuery.data.oldCount} />
            <StatCard label="Submitted NEW" value={complianceQuery.data.submittedNewCount} />
            <StatCard label="Pending (window open)" value={complianceQuery.data.pendingCount} />
            <StatCard label="Defaulted NEW (deadline passed)" value={complianceQuery.data.defaultedNewCount} />
          </div>

          <Card>
            <h2 className="mb-3 text-sm font-semibold text-slate-700">Employees - {complianceQuery.data.financialYear}</h2>
            {complianceQuery.data.rows.length === 0 ? (
              <EmptyState message="No employees in scope for this financial year." />
            ) : (
              <table className="w-full text-xs">
                <thead className="text-slate-500">
                  <tr>
                    <th className="pb-1 text-left">Employee</th>
                    <th className="pb-1 text-left">Status</th>
                  </tr>
                </thead>
                <tbody>
                  {complianceQuery.data.rows.map((row) => (
                    <tr key={row.employeeId} className="border-t border-slate-100">
                      <td className="py-1.5">{row.employeeName} <span className="text-slate-400">({row.employeeCode})</span></td>
                      <td className="py-1.5">{bucketBadge(row.bucket)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </Card>
        </>
      )}
    </div>
  )
}
