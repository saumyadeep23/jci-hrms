import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton } from '../../components/common/ui'
import { ROUTE_LABEL, type PimsGovernanceMatrix, type PimsIssueView } from '../../types/pimsVerification'

const BASE = '/v1/pims'

/**
 * Employee view of "how can this value change?" (server-published governance routes) plus the REPORT_DISCREPANCY route. The subject of a
 * report is always the signed-in employee - the request carries only the field and the description. Do not enter Aadhaar/PAN numbers.
 */
export function PimsDataGovernancePage() {
  const qc = useQueryClient()
  const [fieldCode, setFieldCode] = useState('')
  const [description, setDescription] = useState('')
  const [error, setError] = useState<string | null>(null)
  const matrix = useQuery({ queryKey: ['pims-governance', 'matrix'], queryFn: async () => (await apiClient.get<PimsGovernanceMatrix>(`${BASE}/governance/routes`)).data })
  const mine = useQuery({ queryKey: ['pims-governance', 'mine'], queryFn: async () => (await apiClient.get<PimsIssueView[]>(`${BASE}/ess/discrepancies`)).data })
  const submit = useMutation({
    mutationFn: async () => apiClient.post(`${BASE}/ess/discrepancies`, { fieldCode, description }),
    onSuccess: () => { setError(null); setDescription(''); setFieldCode(''); qc.invalidateQueries({ queryKey: ['pims-governance', 'mine'] }) },
    onError: (e) => setError(describeApiError(e, 'Could not submit the report.')),
  })
  if (matrix.isLoading) return <LoadingState />
  if (matrix.isError || !matrix.data) return <ErrorState message="Could not load the data governance information." />
  const challengeable = matrix.data.fields.filter((f) => f.route !== 'DIRECT_SELF_UPDATE')
  return (
    <div className="space-y-4">
      <PageHeader title="My Data: Changes & Discrepancies" description="See how each part of your record can be changed, and report a value you believe is wrong." />
      <Card>
        <h2 className="mb-2 text-base font-semibold text-slate-800">Report a discrepancy</h2>
        <p className="mb-3 text-sm text-slate-600">HR reviews every report. Do not type Aadhaar or PAN numbers - describe the problem without them. Reporting does not change your record.</p>
        <div className="space-y-3">
          <label className="block text-sm">Which data is wrong?
            <select className="mt-1 w-full rounded border border-slate-300 p-2" value={fieldCode} onChange={(e) => setFieldCode(e.target.value)}>
              <option value="">Select…</option>
              {challengeable.map((f) => <option key={f.fieldCode} value={f.fieldCode}>{f.label}</option>)}
            </select>
          </label>
          <label className="block text-sm">What is wrong?
            <textarea className="mt-1 w-full rounded border border-slate-300 p-2" rows={3} maxLength={1000} value={description} onChange={(e) => setDescription(e.target.value)} />
          </label>
          {error && <p role="alert" className="rounded bg-red-50 p-2 text-sm text-red-700">{error}</p>}
          <PrimaryButton disabled={!fieldCode || !description.trim() || submit.isPending} onClick={() => submit.mutate()}>Submit report</PrimaryButton>
        </div>
      </Card>
      <Card>
        <h2 className="mb-2 text-base font-semibold text-slate-800">My reports</h2>
        {mine.data?.length === 0 && <EmptyState message="You have not reported any discrepancy." />}
        <ul className="space-y-2 text-sm">
          {mine.data?.map((i) => (
            <li key={i.id} className="rounded border border-slate-200 p-2">
              <Badge tone={i.status === 'OPEN' ? 'warning' : 'success'}>{i.status}</Badge> <span className="text-slate-500">{i.fieldCode}</span>
              <p className="mt-1 whitespace-pre-wrap">{i.description}</p>
              {i.resolutionRemarks && <p className="mt-1 text-xs text-slate-500">HR response: {i.resolutionRemarks}</p>}
            </li>
          ))}
        </ul>
      </Card>
      <Card>
        <h2 className="mb-2 text-base font-semibold text-slate-800">How each item can change</h2>
        <p className="mb-2 text-xs text-slate-500">Matrix status: {matrix.data.matrixStatus.replaceAll('_', ' ').toLowerCase()}. Items marked "proposed" have no dedicated workflow yet.</p>
        <ul className="divide-y divide-slate-100 text-sm">
          {matrix.data.fields.map((f) => (
            <li key={f.fieldCode} className="flex flex-col gap-1 py-2 sm:flex-row sm:justify-between">
              <span className="font-medium text-slate-700">{f.label}</span>
              <span className="text-slate-500">{ROUTE_LABEL[f.route]}{!f.implemented && ' (proposed)'}</span>
            </li>
          ))}
        </ul>
      </Card>
    </div>
  )
}
