import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { describeApiError } from '../../lib/apiError'
import { Badge, Card, ErrorState, PrimaryButton, SecondaryButton } from '../common/ui'
import type { BaselineTakeOnResponse } from '../../types/api'

type Reconciliation = {
  id: number; employeeCode: string; employeeName: string; leaveType: string; balanceYear: number
  status: 'LEGACY' | 'RECONCILIATION_REQUIRED' | 'VERIFIED' | 'UNIFIED_ACTIVE'
  openingBalance: number | null; sourceReference: string | null; sourceDocumentRef: string | null
  takeOnAsOfDate: string | null; evidenceReference: string | null; preparedBy: string | null
  certifiedBy: string | null; activatedBy: string | null; openingLedgerEntryId: number | null
}
type Audit = { action: string; actor: string; actionAt: string; reason: string | null }
type ImportResult = { rows: { employeeCode?: string; rowNumber?: number; status: string; message?: string }[] }
const labels = { LEGACY: 'Awaiting preparation', RECONCILIATION_REQUIRED: 'Awaiting certification', VERIFIED: 'Awaiting activation', UNIFIED_ACTIVE: 'Active' }
class ImportRejection extends Error {}

export function LeaveReconciliationPanel({ baselines }: { baselines: BaselineTakeOnResponse[] }) {
  const { hasPermission, me } = useAuth()
  const client = useQueryClient()
  const canView = hasPermission('LEAVE_RECONCILIATION_VIEW')
  const canPrepare = hasPermission('LEAVE_RECONCILIATION_PREPARE')
  const canVerify = hasPermission('LEAVE_RECONCILIATION_VERIFY')
  const canActivate = hasPermission('LEAVE_RECONCILIATION_ACTIVATE')
  const [search, setSearch] = useState('')
  const [selected, setSelected] = useState<Reconciliation | null>(null)
  const [value, setValue] = useState('')
  const [date, setDate] = useState('')
  const [evidence, setEvidence] = useState('')
  const [reason, setReason] = useState('')
  const [auditId, setAuditId] = useState<number | null>(null)
  const [importResult, setImportResult] = useState<ImportResult | null>(null)
  const query = useQuery({
    queryKey: ['leave-reconciliation'], enabled: canView,
    queryFn: async () => {
      const reports = await Promise.all(['report/unreconciled', 'awaiting-activation', 'report/activated'].map(
        async (path) => (await apiClient.get<Reconciliation[]>(`/leave-reconciliation/${path}`)).data,
      ))
      return reports.flat()
    },
  })
  const audit = useQuery({
    queryKey: ['leave-reconciliation-audit', auditId], enabled: canView && auditId !== null,
    queryFn: async () => (await apiClient.get<Audit[]>(`/leave-reconciliation/${auditId}/audit`)).data,
  })
  const mutation = useMutation({
    mutationFn: async ({ path, body }: { path: string; body?: unknown }) => {
      const response = await apiClient.post(`/leave-reconciliation/${path}`, body)
      if (path === 'bulk/import') {
        const result = response.data as ImportResult
        setImportResult(result)
        const rejected = result.rows.find((row) => !['SUCCESS', 'SKIPPED'].includes(row.status))
        if (rejected) throw new ImportRejection(rejected.message ?? 'Some records could not be prepared. Review the results below.')
      }
    },
    onSuccess: async () => {
      setSelected(null)
      await Promise.all([
        client.invalidateQueries({ queryKey: ['leave-reconciliation'] }),
        client.invalidateQueries({ queryKey: ['leave-reconciliation-audit'] }),
        client.invalidateQueries({ queryKey: ['leave-balances-mine'] }),
        client.invalidateQueries({ queryKey: ['leave-application-preview'] }),
      ])
    },
    // Imports commit each row independently. Refresh even after partial failure
    // so successful rows disappear from the preparation list before a retry.
    onError: () => client.invalidateQueries({ queryKey: ['leave-reconciliation'] }),
  })
  if (!canView) return <Card className="mt-6"><h2 className="font-semibold">Leave account activation</h2><p className="mt-2 text-sm">Reconciliation access is required. HR makers prepare balances; an independent HR administrator certifies and activates them.</p></Card>
  const rows = query.data ?? []
  const matches = (code: string) => code.toLowerCase().includes(search.trim().toLowerCase())
  const candidates = baselines.filter((b) => b.status === 'APPROVED' && ['EL', 'HPL'].includes(b.leaveTypeCode) && matches(b.employeeCode)
    && !rows.some((r) => r.employeeCode === b.employeeCode && r.leaveType === b.leaveTypeCode && r.balanceYear === Number(b.asOnDate.slice(0, 4))))
  function prepareBaselines(entries: BaselineTakeOnResponse[]) {
    setImportResult(null)
    mutation.mutate({ path: 'bulk/import', body: entries.map((b) => ({ employeeCode: b.employeeCode, leaveType: b.leaveTypeCode,
      balanceYear: Number(b.asOnDate.slice(0, 4)), balanceValue: b.openingBalance, sourceType: 'SERVICE_BOOK',
      sourceReference: `BASELINE#${b.baselineId}`, sourcePeriod: b.asOnDate.slice(0, 4), takeOnAsOfDate: b.asOnDate,
      sourceDocumentRef: [b.physicalServiceBookFolio, b.verificationOrderRef].filter(Boolean).join('; ') || null })) })
  }
  return <Card className="mt-6">
    <h2 className="text-base font-semibold">Leave reconciliation &amp; activation</h2>
    <p className="mt-1 text-sm text-slate-600">Baseline approval records the opening balance. Prepare it here, have another officer certify it against the service book, then activate the operational leave account. Activation is recorded once in the statutory ledger.</p>
    <label className="mt-3 block text-sm">Filter by employee code<input className="ml-2 rounded border p-2" value={search} onChange={(e) => setSearch(e.target.value)} /></label>
    {query.isLoading && <p>Loading reconciliation records...</p>}
    {query.isError && <><ErrorState message="Could not load reconciliation records." /><SecondaryButton onClick={() => query.refetch()}>Retry</SecondaryButton></>}
    {mutation.isError && <ErrorState message={mutation.error instanceof ImportRejection ? mutation.error.message : describeApiError(mutation.error, 'Could not update the leave account.')} />}
    {importResult && <div className="mt-3 rounded border p-3" role="status">
      <p>Preparation result: {importResult.rows.filter((r) => r.status === 'SUCCESS').length} prepared, {importResult.rows.filter((r) => r.status === 'SKIPPED').length} already present, {importResult.rows.filter((r) => !['SUCCESS', 'SKIPPED'].includes(r.status)).length} unsuccessful.</p>
      {importResult.rows.filter((r) => !['SUCCESS', 'SKIPPED'].includes(r.status)).map((r, i) => <p className="text-sm text-red-700" key={i}>Row {r.rowNumber ?? i + 1} · {r.employeeCode ?? 'Unknown employee'}: {r.message}</p>)}
    </div>}
    {query.isSuccess && <>
      {canPrepare && candidates.length > 0 && <div className="mt-4"><h3 className="font-medium">Approved baselines awaiting preparation</h3>
        <p className="mt-1 text-sm">{candidates.length} EL/HPL records match the employee filter. CL/RH do not require statutory reconciliation. Existing reconciliations are excluded.</p>
        <PrimaryButton className="mt-2" disabled={mutation.isPending || query.isFetching} onClick={() => prepareBaselines(candidates)}>Prepare all matching baselines ({candidates.length})</PrimaryButton>
        {candidates.map((b) => <div className="mt-2 flex items-center gap-3" key={b.baselineId}>
          <span>{b.employeeCode} · {b.leaveTypeCode} · {b.asOnDate} · {b.openingBalance} days</span>
          <SecondaryButton disabled={mutation.isPending || query.isFetching} onClick={() => prepareBaselines([b])}>Prepare {b.employeeCode} {b.leaveTypeCode}</SecondaryButton>
        </div>)}
      </div>}
      <div className="mt-4 overflow-x-auto"><table className="w-full text-sm"><thead><tr className="text-left"><th>Employee</th><th>Leave / year</th><th>Opening days</th><th>Status</th><th>Officers</th><th>Action</th></tr></thead>
        <tbody>{rows.filter((r) => matches(r.employeeCode)).map((r) => <tr key={r.id} className="border-t">
          <td className="py-3">{r.employeeCode} {r.employeeName}</td><td>{r.leaveType} / {r.balanceYear}</td><td>{r.openingBalance ?? 'Unknown'}</td>
          <td><Badge tone={r.status === 'UNIFIED_ACTIVE' ? 'success' : 'warning'}>{labels[r.status]}</Badge></td>
          <td>Prepared: {r.preparedBy ?? '—'}<br />Certified: {r.certifiedBy ?? '—'}<br />Activated: {r.activatedBy ?? '—'}</td>
          <td className="space-x-2">
            {canPrepare && (r.status === 'LEGACY' || (r.status === 'RECONCILIATION_REQUIRED' && !r.preparedBy)) && <SecondaryButton disabled={mutation.isPending} onClick={() => mutation.mutate({ path: `${r.id}/prepare` })}>Prepare</SecondaryButton>}
            {canVerify && r.status === 'RECONCILIATION_REQUIRED' && r.preparedBy && r.preparedBy !== me?.employeeCode && <SecondaryButton disabled={mutation.isPending} onClick={() => { setSelected(r); setValue(r.openingBalance === null ? '' : String(r.openingBalance)); setDate(r.takeOnAsOfDate ?? ''); setEvidence(r.evidenceReference ?? r.sourceDocumentRef ?? ''); setReason('') }}>Certify</SecondaryButton>}
            {canActivate && r.status === 'VERIFIED' && <PrimaryButton disabled={mutation.isPending} onClick={() => mutation.mutate({ path: `${r.id}/activate` })}>Activate {r.employeeCode} {r.leaveType}</PrimaryButton>}
            {canVerify && r.status === 'VERIFIED' && <SecondaryButton disabled={mutation.isPending} onClick={() => { setSelected(r); setReason('') }}>Return for correction</SecondaryButton>}
            <SecondaryButton onClick={() => setAuditId(r.id)}>Audit {r.employeeCode} {r.leaveType}</SecondaryButton>
          </td>
        </tr>)}</tbody></table></div>
      {rows.length === 0 && <p className="mt-3 text-sm">No reconciliation records in your authorised scope. A maker can prepare an approved baseline above.</p>}
    </>}
    {selected && <form className="mt-4 space-y-3 rounded border p-3" onSubmit={(e) => {
      e.preventDefault()
      mutation.mutate(selected.status === 'VERIFIED' ? { path: `${selected.id}/return`, body: { reason } }
        : { path: `${selected.id}/verify`, body: { certifiedValue: Number(value), takeOnAsOfDate: date, evidenceReference: evidence } })
    }}>
      <h3 className="font-medium">{selected.status === 'VERIFIED' ? 'Return' : 'Certify'} {selected.employeeCode} {selected.leaveType} / {selected.balanceYear}</h3>
      {selected.status === 'VERIFIED' ? <label className="block">Reason<input className="ml-2 rounded border p-2" required value={reason} onChange={(e) => setReason(e.target.value)} /></label> : <>
        <p className="text-sm">Confirm the opening balance and date from the supporting records. The preparer cannot certify their own record.</p>
        <label className="block">Certified opening days<input className="ml-2 rounded border p-2" required type="number" min="0" step="0.0001" value={value} onChange={(e) => setValue(e.target.value)} /></label>
        <label className="block">Take-on date<input className="ml-2 rounded border p-2" required type="date" min={`${selected.balanceYear}-01-01`} max={`${selected.balanceYear}-12-31`} value={date} onChange={(e) => setDate(e.target.value)} /></label>
        <label className="block">Evidence reference<input className="ml-2 rounded border p-2" required value={evidence} onChange={(e) => setEvidence(e.target.value)} /></label>
      </>}
      <PrimaryButton type="submit" disabled={mutation.isPending || (selected.status === 'VERIFIED' ? !reason.trim() : !value.trim() || !date || !evidence.trim())}>{selected.status === 'VERIFIED' ? 'Return record' : 'Confirm certification'}</PrimaryButton>
      <SecondaryButton type="button" onClick={() => setSelected(null)}>Close</SecondaryButton>
    </form>}
    {auditId !== null && <div className="mt-4 rounded border p-3"><h3 className="font-medium">Reconciliation audit #{auditId}</h3>
      {audit.isLoading && <p>Loading audit...</p>}{audit.isError && <ErrorState message="Could not load the audit." />}
      {audit.data?.map((a, i) => <p key={i} className="text-sm">{a.actionAt} · {a.action} · {a.actor ?? '—'} · {a.reason ?? ''}</p>)}
      <SecondaryButton onClick={() => setAuditId(null)}>Close audit</SecondaryButton>
    </div>}
  </Card>
}
