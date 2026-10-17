import { useState } from 'react'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { PostManagementLayout } from '../../../components/pims/PostManagementLayout'
import { Card, PageHeader, SecondaryButton } from '../../../components/common/ui'

interface SeniorityRegister {
  id: number
  unitCode: string
  cadreCode: string
  description?: string
  status: string
  representationPeriodDays: number
  representationDeadline?: string
  provisionalVersionId?: string
  finalVersionId?: string
  createdBy: string
  createdAt: string
}

interface SeniorityAuditEntry {
  id: number
  action: string
  actor: string
  actorRole: string
  occurredAt: string
  remarks?: string
  orderReference?: string
}

interface VersionEntry {
  id: string
  employeeId: number
  employeeName: string
  seniorityRank: number
  appointmentType: string
  regularAppointmentDate: string
  eligibilityStatus: string
}

/** Release 13: R&P Seniority and Representation Governance. */
export function SeniorityRegisterPage() {
  const { me } = useAuth()
  const perms = me?.permissions ?? []
  const canView    = perms.includes('SENIORITY_VIEW')
  const canPrepare = perms.includes('SENIORITY_PREPARE')
  const canPublish = perms.includes('SENIORITY_PUBLISH_PROVISIONAL')
  const canDecide  = perms.includes('SENIORITY_DECIDE_REPRESENTATION')
  const canApprove = perms.includes('SENIORITY_FINAL_APPROVE')
  const canExtend  = perms.includes('SENIORITY_EXTEND')

  // Create register form
  const [unitCode, setUnitCode] = useState('')
  const [cadreCode, setCadreCode] = useState('')
  const [description, setDescription] = useState('')
  const [repDays, setRepDays] = useState('30')
  const [extRole, setExtRole] = useState('HR_ADMIN_PERS')
  const [createMsg, setCreateMsg] = useState('')
  const [newReg, setNewReg] = useState<SeniorityRegister | null>(null)

  // Draft entry form
  const [entryRegId, setEntryRegId] = useState('')
  const [employeeId, setEmployeeId] = useState('')
  const [rank, setRank] = useState('')
  const [appointType, setAppointType] = useState('DIRECT_RECRUITMENT')
  const [apptDate, setApptDate] = useState('')
  const [selOrderRef, setSelOrderRef] = useState('')
  const [entryMsg, setEntryMsg] = useState('')

  // Lookup / lifecycle
  const [lookupId, setLookupId] = useState('')
  const [reg, setReg] = useState<SeniorityRegister | null>(null)
  const [entries, setEntries] = useState<VersionEntry[] | null>(null)
  const [audit, setAudit] = useState<SeniorityAuditEntry[] | null>(null)
  const [actionMsg, setActionMsg] = useState('')

  // Representation form
  const [repEntryId, setRepEntryId] = useState('')
  const [repGrounds, setRepGrounds] = useState('')
  const [repMsg, setRepMsg] = useState('')

  // Extend deadline form
  const [extDays, setExtDays] = useState('')
  const [extReason, setExtReason] = useState('')
  const [extOrderRef, setExtOrderRef] = useState('')
  const [extMsg, setExtMsg] = useState('')

  const hasAnyAccess = canView || canPrepare || canPublish || canDecide || canApprove || canExtend

  async function createRegister() {
    if (!unitCode || !cadreCode || !repDays) return setCreateMsg('Unit code, cadre code, and representation period are required.')
    try {
      const resp = await apiClient.post<SeniorityRegister>('/v1/seniority-registers', {
        unitCode, cadreCode, description: description || undefined,
        representationPeriodDays: +repDays,
        extensionAuthorityRole: extRole || undefined,
      })
      setNewReg(resp.data)
      setCreateMsg('Register created (ID: ' + resp.data.id + '). Status: DRAFT.')
    } catch {
      setCreateMsg('Creation failed. Verify unit code is unique for this cadre.')
    }
  }

  async function addDraftEntry() {
    if (!entryRegId || !employeeId || !rank || !apptDate)
      return setEntryMsg('Register ID, employee, rank, and appointment date are required.')
    try {
      await apiClient.post('/v1/seniority-registers/' + entryRegId + '/entries', {
        employeeId: +employeeId, seniorityRank: +rank,
        appointmentType: appointType,
        regularAppointmentDate: apptDate,
        selectionOrderReference: appointType === 'DIRECT_RECRUITMENT' ? selOrderRef || undefined : undefined,
        selectListReference: appointType === 'PROMOTION' ? selOrderRef || undefined : undefined,
      })
      setEntryMsg('Entry added at rank ' + rank + '.')
    } catch {
      setEntryMsg('Entry failed. Check rank uniqueness and required order reference for appointment type.')
    }
  }

  async function loadRegister() {
    if (!lookupId) return
    try {
      const r = await apiClient.get<SeniorityRegister>('/v1/seniority-registers/' + lookupId)
      setReg(r.data)
      setEntries(null)
      setAudit(null)
      setActionMsg('')
    } catch {
      setActionMsg('Register not found or access denied.')
      setReg(null)
    }
  }

  async function loadEntries(versionType: 'PROVISIONAL' | 'FINAL') {
    if (!reg) return
    try {
      const r = await apiClient.get<VersionEntry[]>('/v1/seniority-registers/' + reg.id + '/entries?version=' + versionType)
      setEntries(r.data)
      setActionMsg('')
    } catch {
      setActionMsg('Could not load ' + versionType.toLowerCase() + ' entries.')
    }
  }

  async function loadAudit() {
    if (!reg) return
    try {
      const a = await apiClient.get<SeniorityAuditEntry[]>('/v1/seniority-registers/' + reg.id + '/audit')
      setAudit(a.data)
      setActionMsg('')
    } catch {
      setActionMsg('Could not load audit timeline.')
    }
  }

  async function doAction(action: string, body?: Record<string, unknown>) {
    if (!reg) return
    try {
      const resp = await apiClient.post<SeniorityRegister>('/v1/seniority-registers/' + reg.id + '/' + action, body ?? {})
      setReg(resp.data)
      setActionMsg(action.replace(/-/g, ' ').toUpperCase() + ' completed. Status: ' + resp.data.status)
      setEntries(null)
      setAudit(null)
    } catch {
      setActionMsg(action + ' failed. Check lifecycle state, role assignment, and unresolved representations.')
    }
  }

  async function submitRepresentation() {
    if (!reg || !repEntryId || !repGrounds.trim()) return setRepMsg('Entry ID and grounds are required.')
    try {
      await apiClient.post('/v1/seniority-registers/' + reg.id + '/entries/' + repEntryId + '/representations', {
        grounds: repGrounds,
      })
      setRepMsg('Representation submitted successfully.')
    } catch {
      setRepMsg('Submission failed. Deadline may have passed, or entry does not belong to this register.')
    }
  }

  async function extendDeadline() {
    if (!reg || !extDays || !extOrderRef.trim()) return setExtMsg('Additional days and order reference are required.')
    try {
      const resp = await apiClient.post<SeniorityRegister>('/v1/seniority-registers/' + reg.id + '/extend-deadline', {
        additionalDays: +extDays,
        reason: extReason || undefined,
        orderReference: extOrderRef,
      })
      setReg(resp.data)
      setExtMsg('Deadline extended. New deadline: ' + resp.data.representationDeadline)
    } catch {
      setExtMsg('Extension failed. Verify the register is in PROVISIONAL_PUBLISHED status and your role matches extension authority.')
    }
  }

  if (!hasAnyAccess) {
    return (
      <PostManagementLayout>
        <PageHeader title="Seniority Register"
          description="Release 13 R&P seniority and representation governance." />
        <Card><p>No access. Seniority permissions come from your current role assignment.</p></Card>
      </PostManagementLayout>
    )
  }

  return (
    <PostManagementLayout>
      <PageHeader title="Seniority Register"
        description="Release 13 R&P seniority and representation governance." />

      <p className="rounded border border-amber-300 bg-amber-50 p-3 text-sm mb-4">
        Seniority registers are governance records only. They do not allocate posts, trigger promotions, or
        alter incumbency. The final published version is authoritative input to R&amp;P panels (Release 8).
        Rank ordering must be supported by selection order or select list references. No tie-break rules
        based on DOB or employee number are applied — disputes must be resolved through representation.
      </p>

      {/* Section 1 — Create register */}
      {canPrepare && (
        <Card>
          <h3 className="font-semibold mb-2">1. Create seniority register</h3>
          <div className="grid grid-cols-2 gap-2">
            <label>Unit code <input value={unitCode} onChange={e => setUnitCode(e.target.value)} /></label>
            <label>Cadre code <input value={cadreCode} onChange={e => setCadreCode(e.target.value)} /></label>
            <label>Description <input value={description} onChange={e => setDescription(e.target.value)} /></label>
            <label>Representation period (days) <input type="number" value={repDays} onChange={e => setRepDays(e.target.value)} /></label>
            <label>Extension authority role <input value={extRole} onChange={e => setExtRole(e.target.value)} /></label>
          </div>
          <SecondaryButton onClick={createRegister}>Create register</SecondaryButton>
          {createMsg && <p className="mt-2 text-sm">{createMsg}</p>}
          {newReg && <p className="text-xs text-slate-500 mt-1">Register ID: {newReg.id}</p>}
        </Card>
      )}

      {/* Section 2 — Add draft entries */}
      {canPrepare && (
        <Card>
          <h3 className="font-semibold mb-2">2. Add draft entry to register</h3>
          <div className="grid grid-cols-2 gap-2">
            <label>Register ID <input value={entryRegId} onChange={e => setEntryRegId(e.target.value)} /></label>
            <label>Employee ID <input value={employeeId} onChange={e => setEmployeeId(e.target.value)} /></label>
            <label>Seniority rank <input type="number" value={rank} onChange={e => setRank(e.target.value)} /></label>
            <label>Appointment type
              <select value={appointType} onChange={e => setAppointType(e.target.value)}>
                <option value="DIRECT_RECRUITMENT">Direct recruitment</option>
                <option value="PROMOTION">Promotion</option>
              </select>
            </label>
            <label>Regular appointment date <input type="date" value={apptDate} onChange={e => setApptDate(e.target.value)} /></label>
            <label>{appointType === 'DIRECT_RECRUITMENT' ? 'Selection order reference' : 'Select list reference'}
              <input value={selOrderRef} onChange={e => setSelOrderRef(e.target.value)} />
            </label>
          </div>
          <SecondaryButton onClick={addDraftEntry}>Add entry</SecondaryButton>
          {entryMsg && <p className="mt-2 text-sm">{entryMsg}</p>}
        </Card>
      )}

      {/* Section 3 — Lifecycle management */}
      {(canView || canPublish || canDecide || canApprove) && (
        <Card>
          <h3 className="font-semibold mb-2">3. Manage register lifecycle</h3>
          <label>Register ID <input value={lookupId} onChange={e => setLookupId(e.target.value)} /></label>
          <SecondaryButton onClick={loadRegister}>Load register</SecondaryButton>

          {reg && (
            <div className="mt-3 space-y-2" data-testid="register-detail">
              <p>Register <strong>#{reg.id}</strong> — Unit: <strong>{reg.unitCode}</strong> — Cadre: <strong>{reg.cadreCode}</strong></p>
              <p>Status: <strong>{reg.status}</strong></p>
              {reg.representationDeadline && <p>Representation deadline: {reg.representationDeadline}</p>}
              <div className="flex gap-2 flex-wrap">
                {canView && reg.provisionalVersionId && (
                  <SecondaryButton onClick={() => loadEntries('PROVISIONAL')}>Load provisional entries</SecondaryButton>
                )}
                {canView && reg.finalVersionId && (
                  <SecondaryButton onClick={() => loadEntries('FINAL')}>Load final entries</SecondaryButton>
                )}
                {canPublish && reg.status === 'DRAFT' && (
                  <SecondaryButton onClick={() => doAction('publish-provisional', {})}>Publish provisional</SecondaryButton>
                )}
                {canDecide && reg.status === 'PROVISIONAL_PUBLISHED' && (
                  <SecondaryButton onClick={() => doAction('close-representations')}>Close representations</SecondaryButton>
                )}
                {canApprove && reg.status === 'REPRESENTATIONS_CLOSED' && (
                  <SecondaryButton onClick={() => doAction('final-approve', {})}>Final approve</SecondaryButton>
                )}
                {canDecide && reg.status === 'APPROVED' && (
                  <SecondaryButton onClick={() => doAction('publish-final', {})}>Publish final</SecondaryButton>
                )}
                {canView && (
                  <SecondaryButton onClick={loadAudit}>Load audit timeline</SecondaryButton>
                )}
              </div>
              {actionMsg && <p className="text-sm mt-1">{actionMsg}</p>}
            </div>
          )}

          {entries && (
            <div className="mt-4" data-testid="version-entries">
              <h4 className="font-semibold">Version entries ({entries.length})</h4>
              <table className="text-xs w-full mt-1 border-collapse">
                <thead><tr>
                  <th className="text-left p-1 border">Rank</th>
                  <th className="text-left p-1 border">Employee</th>
                  <th className="text-left p-1 border">Type</th>
                  <th className="text-left p-1 border">Appointment date</th>
                  <th className="text-left p-1 border">Eligibility</th>
                </tr></thead>
                <tbody>
                  {entries.map(e => (
                    <tr key={e.id}>
                      <td className="p-1 border">{e.seniorityRank}</td>
                      <td className="p-1 border">{e.employeeName} ({e.employeeId})</td>
                      <td className="p-1 border">{e.appointmentType}</td>
                      <td className="p-1 border">{e.regularAppointmentDate}</td>
                      <td className="p-1 border">{e.eligibilityStatus}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          {audit && (
            <div className="mt-4" data-testid="audit-timeline">
              <h4 className="font-semibold">Audit timeline ({audit.length} entries)</h4>
              <table className="text-xs w-full mt-1 border-collapse">
                <thead><tr>
                  <th className="text-left p-1 border">Action</th>
                  <th className="text-left p-1 border">Actor</th>
                  <th className="text-left p-1 border">Role</th>
                  <th className="text-left p-1 border">When</th>
                  <th className="text-left p-1 border">Order ref</th>
                </tr></thead>
                <tbody>
                  {audit.map(a => (
                    <tr key={a.id}>
                      <td className="p-1 border">{a.action}</td>
                      <td className="p-1 border">{a.actor}</td>
                      <td className="p-1 border">{a.actorRole}</td>
                      <td className="p-1 border">{a.occurredAt}</td>
                      <td className="p-1 border">{a.orderReference ?? '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </Card>
      )}

      {/* Section 4 — Submit own representation */}
      <Card>
        <h3 className="font-semibold mb-2">4. Submit representation on own entry</h3>
        <p className="text-xs text-slate-500 mb-2">Any employee may submit a representation on their own seniority entry during the open representation period.</p>
        <div className="grid grid-cols-2 gap-2">
          <label>Register ID <input value={reg?.id?.toString() ?? lookupId} readOnly /></label>
          <label>Your version entry ID <input value={repEntryId} onChange={e => setRepEntryId(e.target.value)} /></label>
          <label className="col-span-2">Grounds for representation
            <textarea className="w-full" value={repGrounds} onChange={e => setRepGrounds(e.target.value)} rows={3} />
          </label>
        </div>
        <SecondaryButton onClick={submitRepresentation}>Submit representation</SecondaryButton>
        {repMsg && <p className="mt-2 text-sm">{repMsg}</p>}
      </Card>

      {/* Section 5 — Extend representation deadline */}
      {canExtend && (
        <Card>
          <h3 className="font-semibold mb-2">5. Extend representation deadline</h3>
          <p className="text-xs text-slate-500 mb-2">Only the configured extension authority role may extend. Extension is recorded with an immutable order reference.</p>
          <div className="grid grid-cols-2 gap-2">
            <label>Additional days <input type="number" value={extDays} onChange={e => setExtDays(e.target.value)} /></label>
            <label>Order / notification reference <input value={extOrderRef} onChange={e => setExtOrderRef(e.target.value)} /></label>
            <label className="col-span-2">Reason <input value={extReason} onChange={e => setExtReason(e.target.value)} /></label>
          </div>
          <SecondaryButton onClick={extendDeadline}>Extend deadline</SecondaryButton>
          {extMsg && <p className="mt-2 text-sm">{extMsg}</p>}
        </Card>
      )}
    </PostManagementLayout>
  )
}
