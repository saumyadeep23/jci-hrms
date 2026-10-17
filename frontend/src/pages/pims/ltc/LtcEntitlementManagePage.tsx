import { useState } from 'react'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { LtcLayout } from '../../../components/pims/LtcLayout'
import { errorMessage } from './ltc-workflow'

interface EmployeeContext {
  employeeId: number
  employeeCode: string
  fullName: string
  designationTitle: string | null
  gradeScaleCode: string | null
  employeeStatus: string
}

interface EntitlementRow {
  id: number
  regime: string
  entitlementType: string
  blockStartYear: number | null
  blockEndYear: number | null
  subBlockStartYear: number | null
  subBlockEndYear: number | null
  freshRecruitServiceYear: number | null
  originalValidityStart: string
  originalValidityEnd: string
  carryForward: boolean
  carryForwardValidityEnd: string | null
  govtExtensionNotificationRef?: string | null
  govtExtensionValidityEnd?: string | null
  effectiveValidityEnd?: string | null
  status: string
  lastStatusChangeReason?: string | null
}

interface EntitlementSummary {
  employeeId: number
  availableCount: number
  reservedCount: number
  consumedCount: number
  expiredCount: number
  unavailableCount?: number
  entries: EntitlementRow[]
}

interface HistoryEntry {
  action: string
  performedBy: string | null
  timestamp: string
  previousState: string | null
  newState: string | null
}

type Phase = 'INITIAL' | 'SEARCHING' | 'FOUND' | 'NOT_FOUND' | 'CONFIRMING' | 'GENERATING' | 'SUCCESS' | 'ERROR'
type RowAction = 'MARK_UNAVAILABLE' | 'RESTORE'

function statusBadge(status: string) {
  const colours: Record<string, string> = {
    AVAILABLE:   'text-green-700 bg-green-50 border-green-200',
    RESERVED:    'text-yellow-700 bg-yellow-50 border-yellow-200',
    CONSUMED:    'text-blue-700 bg-blue-50 border-blue-200',
    EXPIRED:     'text-slate-500 bg-slate-50 border-slate-200',
    UNAVAILABLE: 'text-red-700 bg-red-50 border-red-200',
  }
  return (
    <span className={`inline-block rounded border px-1.5 py-0.5 text-xs font-medium ${colours[status] ?? 'text-slate-700'}`}>
      {status}
    </span>
  )
}

function blockLabel(row: EntitlementRow) {
  if (row.regime === 'FRESH_RECRUIT') return `Service Year ${row.freshRecruitServiceYear ?? '?'}`
  if (row.subBlockStartYear) return `Block ${row.blockStartYear}–${row.blockEndYear} · Sub-block ${row.subBlockStartYear}–${row.subBlockEndYear}`
  return `Block ${row.blockStartYear}–${row.blockEndYear}`
}

function validityLabel(row: EntitlementRow) {
  const parts: string[] = [`Original: ${row.originalValidityStart} – ${row.originalValidityEnd}`]
  if (row.carryForward && row.carryForwardValidityEnd) {
    parts.push(`Carry-forward to ${row.carryForwardValidityEnd}`)
  }
  if (row.govtExtensionValidityEnd) {
    parts.push(`Govt extension to ${row.govtExtensionValidityEnd}${row.govtExtensionNotificationRef ? ` (${row.govtExtensionNotificationRef})` : ''}`)
  }
  return parts
}

export function LtcEntitlementManagePage() {
  const { me } = useAuth()
  const permissions = me?.permissions ?? []
  const canManage = permissions.includes('LTC_ENTITLEMENT_MANAGE')
  const canView   = permissions.includes('LTC_ENTITLEMENT_VIEW') || canManage

  const [code, setCode] = useState('')
  const [phase, setPhase] = useState<Phase>('INITIAL')
  const [employee, setEmployee] = useState<EmployeeContext | null>(null)
  const [summary, setSummary] = useState<EntitlementSummary | null>(null)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')

  // Row-level administrative action state (Mark Unavailable / Restore)
  const [rowAction, setRowAction] = useState<{ row: EntitlementRow; action: RowAction } | null>(null)
  const [rowReason, setRowReason] = useState('')
  const [rowBusy, setRowBusy] = useState(false)
  const [rowError, setRowError] = useState('')

  // View History modal
  const [historyFor, setHistoryFor] = useState<EntitlementRow | null>(null)
  const [history, setHistory] = useState<HistoryEntry[] | null>(null)
  const [historyError, setHistoryError] = useState('')

  if (!canView) return <p role="alert">You do not have access to LTC Entitlement Management.</p>

  async function lookup(e: React.FormEvent) {
    e.preventDefault()
    if (!code.trim()) return
    setPhase('SEARCHING')
    setError('')
    setNotice('')
    setEmployee(null)
    setSummary(null)
    try {
      const [empRes, sumRes] = await Promise.all([
        apiClient.get<EmployeeContext>(`/v1/ltc/integration/employee/${encodeURIComponent(code.trim())}`),
        apiClient.get<EntitlementSummary>(`/v1/ltc/entitlement/by-code/${encodeURIComponent(code.trim())}/summary`),
      ])
      setEmployee(empRes.data)
      setSummary(sumRes.data)
      setPhase('FOUND')
    } catch (err) {
      const msg = errorMessage(err)
      if (msg.toLowerCase().includes('not found')) {
        setPhase('NOT_FOUND')
      } else {
        setError(msg)
        setPhase('ERROR')
      }
    }
  }

  function requestConfirm() {
    setError('')
    setPhase('CONFIRMING')
  }

  function cancelConfirm() {
    setPhase('FOUND')
  }

  async function executeRefresh() {
    if (!employee) return
    setPhase('GENERATING')
    setError('')
    try {
      const res = await apiClient.post<EntitlementSummary>(
        `/v1/ltc/entitlement/by-code/${encodeURIComponent(employee.employeeCode)}/refresh`
      )
      setSummary(res.data)
      const { availableCount, reservedCount, consumedCount, expiredCount } = res.data
      setNotice(
        `Entitlement refreshed — ${availableCount} available, ${reservedCount} reserved, ${consumedCount} consumed, ${expiredCount} expired.`
      )
      setPhase('SUCCESS')
    } catch (err) {
      setError(errorMessage(err))
      setPhase('FOUND')
    }
  }

  function openRowAction(row: EntitlementRow, action: RowAction) {
    setRowAction({ row, action })
    setRowReason('')
    setRowError('')
  }

  function cancelRowAction() {
    setRowAction(null)
    setRowReason('')
    setRowError('')
  }

  async function confirmRowAction() {
    if (!rowAction || !employee) return
    if (!rowReason.trim()) {
      setRowError('A reason is required.')
      return
    }
    setRowBusy(true)
    setRowError('')
    try {
      const path = rowAction.action === 'MARK_UNAVAILABLE' ? 'mark-unavailable' : 'restore'
      const res = await apiClient.post<EntitlementSummary>(
        `/v1/ltc/entitlement/${rowAction.row.id}/${path}`,
        { reason: rowReason.trim() }
      )
      setSummary(res.data)
      setNotice(
        rowAction.action === 'MARK_UNAVAILABLE'
          ? 'Entitlement marked unavailable.'
          : 'Entitlement restored to available.'
      )
      setRowAction(null)
      setRowReason('')
    } catch (err) {
      setRowError(errorMessage(err))
    } finally {
      setRowBusy(false)
    }
  }

  async function openHistory(row: EntitlementRow) {
    setHistoryFor(row)
    setHistory(null)
    setHistoryError('')
    try {
      const res = await apiClient.get<HistoryEntry[]>(`/v1/ltc/entitlement/${row.id}/history`)
      setHistory(res.data)
    } catch (err) {
      setHistoryError(errorMessage(err))
    }
  }

  const busy = phase === 'SEARCHING' || phase === 'GENERATING'

  return (
    <LtcLayout>
      <h1 className="text-2xl font-semibold">LTC Entitlement Management</h1>
      <p className="mt-1 text-sm text-slate-600">
        Generate or refresh an employee's LTC entitlement ledger. Missing eligible entries are created, carry-forward is updated, and stale AVAILABLE entries are expired. RESERVED and CONSUMED entries are never modified.
      </p>

      {/* Employee Code Search */}
      <form aria-label="Employee lookup" onSubmit={e => void lookup(e)} className="mt-6 flex gap-2">
        <label className="flex items-center gap-2 text-sm font-medium">
          Employee Code
          <input
            className="rounded border border-slate-300 px-3 py-1.5 text-sm"
            value={code}
            onChange={e => setCode(e.target.value)}
            placeholder="e.g. 2801"
            disabled={busy}
            aria-label="Employee Code"
          />
        </label>
        <button
          type="submit"
          disabled={busy || !code.trim()}
          className="rounded border px-3 py-1.5 text-sm"
        >
          {phase === 'SEARCHING' ? 'Searching…' : 'Look up'}
        </button>
      </form>

      {/* Notifications */}
      {error  && <p role="alert"  className="mt-4 text-red-700">{error}</p>}
      {notice && <p role="status" className="mt-4 text-green-700">{notice}</p>}

      {phase === 'NOT_FOUND' && (
        <p role="alert" className="mt-4 text-slate-600">
          No employee found with code <strong>{code.trim()}</strong>.
        </p>
      )}

      {/* Employee Context Card */}
      {employee && (phase === 'FOUND' || phase === 'CONFIRMING' || phase === 'GENERATING' || phase === 'SUCCESS') && (
        <section aria-label="Employee details" className="mt-6 rounded border p-4">
          <h2 className="font-semibold">{employee.fullName}</h2>
          <p className="text-sm text-slate-600">
            Code: <strong>{employee.employeeCode}</strong>
            {employee.designationTitle && <> · {employee.designationTitle}</>}
            {employee.gradeScaleCode && <> · Grade {employee.gradeScaleCode}</>}
            {' · '}
            <span className={employee.employeeStatus === 'ACTIVE' ? 'text-green-700' : 'text-slate-500'}>
              {employee.employeeStatus}
            </span>
          </p>
        </section>
      )}

      {/* Current Entitlement Table */}
      {summary && (phase === 'FOUND' || phase === 'CONFIRMING' || phase === 'GENERATING' || phase === 'SUCCESS') && (
        <section aria-label="Current entitlements" className="mt-4">
          <h3 className="mb-2 font-medium">Current Entitlement Ledger</h3>
          {summary.entries.length === 0 ? (
            <p className="text-sm text-slate-500">No entitlement record currently exists for this employee.</p>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-sm">
                <thead>
                  <tr className="border-b text-left text-xs text-slate-500">
                    <th className="py-1 pr-4">Block / Period</th>
                    <th className="py-1 pr-4">Type</th>
                    <th className="py-1 pr-4">Validity</th>
                    <th className="py-1 pr-4">Status</th>
                    {canManage && <th className="py-1">Actions</th>}
                  </tr>
                </thead>
                <tbody>
                  {summary.entries.map(row => (
                    <tr key={row.id} className="border-b last:border-0 align-top">
                      <td className="py-1.5 pr-4">{blockLabel(row)}</td>
                      <td className="py-1.5 pr-4">{row.entitlementType.replace(/_/g, ' ')}</td>
                      <td className="py-1.5 pr-4">
                        {validityLabel(row).map((line, i) => <div key={i}>{line}</div>)}
                      </td>
                      <td className="py-1.5 pr-4">{statusBadge(row.status)}</td>
                      {canManage && (
                        <td className="py-1.5">
                          <div className="flex flex-wrap gap-2">
                            {row.status === 'AVAILABLE' && (
                              <button
                                className="rounded border px-2 py-1 text-xs"
                                onClick={() => openRowAction(row, 'MARK_UNAVAILABLE')}
                              >
                                Mark Unavailable
                              </button>
                            )}
                            {row.status === 'UNAVAILABLE' && (
                              <button
                                className="rounded border px-2 py-1 text-xs"
                                onClick={() => openRowAction(row, 'RESTORE')}
                              >
                                Restore Availability
                              </button>
                            )}
                            <button
                              className="rounded border px-2 py-1 text-xs"
                              onClick={() => void openHistory(row)}
                            >
                              View History
                            </button>
                          </div>
                        </td>
                      )}
                    </tr>
                  ))}
                </tbody>
              </table>
              <p className="mt-2 text-xs text-slate-500">
                {summary.availableCount} available · {summary.reservedCount} reserved · {summary.consumedCount} consumed · {summary.expiredCount} expired
                {typeof summary.unavailableCount === 'number' && ` · ${summary.unavailableCount} unavailable`}
              </p>
            </div>
          )}

          {/* Generate / Refresh action */}
          {canManage && phase !== 'CONFIRMING' && phase !== 'GENERATING' && (
            <button
              className="mt-4 rounded border px-4 py-2 text-sm font-medium"
              onClick={requestConfirm}
              disabled={busy}
            >
              Generate / Refresh Entitlement
            </button>
          )}
        </section>
      )}

      {/* Confirmation Modal: Generate/Refresh */}
      {phase === 'CONFIRMING' && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label="Confirm entitlement refresh"
          className="mt-6 rounded border border-yellow-300 bg-yellow-50 p-4"
        >
          <h3 className="mb-2 font-semibold">Confirm: Generate / Refresh Entitlement</h3>
          <ul className="mb-4 list-disc pl-5 text-sm">
            <li>Missing eligible entitlement entries will be created.</li>
            <li>Carry-forward validity will be recalculated and updated.</li>
            <li>Stale AVAILABLE entries that have passed their validity will be expired.</li>
            <li>RESERVED and CONSUMED entries are never modified or reset.</li>
          </ul>
          <p className="mb-4 text-sm">
            Employee: <strong>{employee?.fullName}</strong> ({employee?.employeeCode})
          </p>
          <div className="flex gap-3">
            <button
              className="rounded border px-4 py-2 text-sm font-medium"
              onClick={() => void executeRefresh()}
              disabled={busy}
            >
              Confirm and generate
            </button>
            <button
              className="rounded border px-4 py-2 text-sm"
              onClick={cancelConfirm}
              disabled={busy}
            >
              Cancel
            </button>
          </div>
        </div>
      )}

      {phase === 'GENERATING' && (
        <p role="status" className="mt-4 text-slate-600">Generating entitlement…</p>
      )}

      {/* Confirmation Modal: Mark Unavailable / Restore */}
      {rowAction && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label={rowAction.action === 'MARK_UNAVAILABLE' ? 'Confirm mark unavailable' : 'Confirm restore availability'}
          className="mt-6 rounded border border-yellow-300 bg-yellow-50 p-4"
        >
          <h3 className="mb-2 font-semibold">
            {rowAction.action === 'MARK_UNAVAILABLE' ? 'Confirm: Mark Unavailable' : 'Confirm: Restore Availability'}
          </h3>
          <p className="mb-2 text-sm">
            {blockLabel(rowAction.row)} · {rowAction.row.entitlementType.replace(/_/g, ' ')}
          </p>
          {rowAction.action === 'MARK_UNAVAILABLE' ? (
            <p className="mb-2 text-sm">
              This administratively disables the entitlement. The record and its history are retained — this is not a delete.
            </p>
          ) : (
            <p className="mb-2 text-sm">
              Eligibility, validity and (where applicable) Home Town eligibility will be revalidated before restoring.
            </p>
          )}
          <label className="mb-3 block text-sm font-medium">
            Reason (required)
            <textarea
              className="mt-1 block w-full rounded border border-slate-300 p-2 text-sm"
              value={rowReason}
              onChange={e => setRowReason(e.target.value)}
              disabled={rowBusy}
            />
          </label>
          {rowError && <p role="alert" className="mb-3 text-red-700">{rowError}</p>}
          <div className="flex gap-3">
            <button
              className="rounded border px-4 py-2 text-sm font-medium"
              onClick={() => void confirmRowAction()}
              disabled={rowBusy || !rowReason.trim()}
            >
              {rowBusy ? 'Submitting…' : 'Confirm'}
            </button>
            <button
              className="rounded border px-4 py-2 text-sm"
              onClick={cancelRowAction}
              disabled={rowBusy}
            >
              Cancel
            </button>
          </div>
        </div>
      )}

      {/* View History Modal */}
      {historyFor && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label="Entitlement history"
          className="mt-6 rounded border p-4"
        >
          <div className="mb-2 flex items-center justify-between">
            <h3 className="font-semibold">
              History — {blockLabel(historyFor)} · {historyFor.entitlementType.replace(/_/g, ' ')}
            </h3>
            <button className="rounded border px-2 py-1 text-xs" onClick={() => setHistoryFor(null)}>Close</button>
          </div>
          {historyError && <p role="alert" className="text-red-700">{historyError}</p>}
          {!historyError && !history && <p className="text-sm text-slate-500">Loading…</p>}
          {history && history.length === 0 && <p className="text-sm text-slate-500">No history recorded yet.</p>}
          {history && history.length > 0 && (
            <ul className="space-y-2 text-sm">
              {history.map((h, i) => (
                <li key={i} className="border-b pb-2 last:border-0">
                  <span className="font-medium">{h.action}</span>
                  {h.performedBy && <> by {h.performedBy}</>}
                  {' '}on {new Date(h.timestamp).toLocaleString()}
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
    </LtcLayout>
  )
}
