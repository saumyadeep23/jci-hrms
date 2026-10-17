import { useState } from 'react'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { PostManagementLayout } from '../../../components/pims/PostManagementLayout'
import { Card, PageHeader, SecondaryButton } from '../../../components/common/ui'

interface SeparationRequest {
  id: number
  requestNumber: string
  status: string
  reason: string
  effectiveDate: string
  evidenceReference: string
  submittedBy?: string
  approvedBy?: string
  movementRequestId?: number
}

interface AuditEntry {
  id: number
  action: string
  actor: string
  actorRole: string
  occurredAt: string
  reason: string
  effectiveDate: string
  beforeSnapshot?: string
  afterSnapshot?: string
}

export function SeparationPage() {
  const { me } = useAuth()
  const canSubmit = me?.permissions.includes('WORKFORCE_SEPARATION_SUBMIT') ?? false
  const canApprove = me?.permissions.includes('WORKFORCE_SEPARATION_APPROVE') ?? false
  const canView = me?.permissions.includes('WORKFORCE_SEPARATION_VIEW') ?? false

  // Create form
  const [employeeId, setEmployeeId] = useState('')
  const [postId, setPostId] = useState('')
  const [effectiveDate, setDate] = useState('')
  const [evidence, setEvidence] = useState('')
  const [reason, setReason] = useState('RETIREMENT')
  const [message, setMessage] = useState('')

  // View / act on existing request
  const [lookupId, setLookupId] = useState('')
  const [request, setRequest] = useState<SeparationRequest | null>(null)
  const [audit, setAudit] = useState<AuditEntry[] | null>(null)
  const [actionMsg, setActionMsg] = useState('')

  const hasAnyAccess = canSubmit || canApprove || canView

  async function create() {
    if (!employeeId || !postId || !effectiveDate || !evidence.trim())
      return setMessage('Employee, substantive post, effective date, and evidence/reference are required.')
    try {
      const resp = await apiClient.post<SeparationRequest>('/v1/workforce-separations', {
        employeeId: +employeeId, postId: +postId, reason, effectiveDate,
        evidenceReference: evidence, correlationKey: crypto.randomUUID(),
      })
      setMessage('Draft created. Next action: submit for independent approval.')
      setRequest(resp.data)
      setAudit(null)
    } catch {
      setMessage('Request failed. Verify the active substantive incumbency and business date.')
    }
  }

  async function loadRequest() {
    if (!lookupId) return
    try {
      const r = await apiClient.get<SeparationRequest>('/v1/workforce-separations/' + lookupId)
      setRequest(r.data)
      setActionMsg('')
      setAudit(null)
    } catch {
      setActionMsg('Request not found or access denied.')
      setRequest(null)
    }
  }

  async function loadAudit() {
    if (!request) return
    try {
      const a = await apiClient.get<AuditEntry[]>('/v1/workforce-separations/' + request.id + '/audit')
      setAudit(a.data)
    } catch {
      setActionMsg('Could not load audit timeline.')
    }
  }

  async function doAction(action: 'submit' | 'approve' | 'effect' | 'withdraw') {
    if (!request) return
    try {
      const resp = await apiClient.post<SeparationRequest>(
        '/v1/workforce-separations/' + request.id + '/' + action, {})
      setRequest(resp.data)
      setActionMsg(action.toUpperCase() + ' completed. Status: ' + resp.data.status)
      setAudit(null)
    } catch {
      setActionMsg(action + ' failed. Check eligibility and role assignment.')
    }
  }

  if (!hasAnyAccess) {
    return (
      <PostManagementLayout>
        <PageHeader title="Workforce Separation & Vacancy Release"
          description="Release 11 releases the same substantive seat through POST-07." />
        <Card><p>No access. Permissions come from your current account.</p></Card>
      </PostManagementLayout>
    )
  }

  return (
    <PostManagementLayout>
      <PageHeader title="Workforce Separation & Vacancy Release"
        description="Release 11 releases the same substantive seat through POST-07." />

      {canSubmit && (
        <Card>
          <h3 className="font-semibold mb-2">Create Separation Draft</h3>
          <label>Employee ID <input value={employeeId} onChange={e => setEmployeeId(e.target.value)} /></label>
          <label> Post ID <input value={postId} onChange={e => setPostId(e.target.value)} /></label>
          <label> Effective date <input type="date" value={effectiveDate} onChange={e => setDate(e.target.value)} /></label>
          <label> Reason <select value={reason} onChange={e => setReason(e.target.value)}>
            {['RETIREMENT', 'RESIGNATION', 'TERMINATION', 'DEATH', 'DEPUTATION_OUT'].map(x =>
              <option key={x}>{x}</option>)}
          </select></label>
          <label> Evidence/reference <input value={evidence} onChange={e => setEvidence(e.target.value)} /></label>
          <SecondaryButton onClick={create}>Create draft</SecondaryButton>
          {message && <p className="mt-3 text-sm">{message}</p>}
        </Card>
      )}

      <Card>
        <h3 className="font-semibold mb-2">Manage Separation Request</h3>
        <label>Request ID <input value={lookupId} onChange={e => setLookupId(e.target.value)} /></label>
        <SecondaryButton onClick={loadRequest}>Load</SecondaryButton>

        {request && (
          <div className="mt-3 space-y-2">
            <p>Request: <strong>{request.requestNumber}</strong> — Status: <strong>{request.status}</strong></p>
            <p>Reason: {request.reason} | Effective: {request.effectiveDate}</p>
            {request.movementRequestId && (
              <p className="text-green-700">Post vacancy released — movement #{request.movementRequestId}</p>
            )}
            <div className="flex gap-2 flex-wrap">
              {canSubmit && request.status === 'DRAFT' && (
                <SecondaryButton onClick={() => doAction('submit')}>Submit</SecondaryButton>
              )}
              {canSubmit && (request.status === 'DRAFT' || request.status === 'SUBMITTED') && (
                <SecondaryButton onClick={() => doAction('withdraw')}>Withdraw</SecondaryButton>
              )}
              {canApprove && request.status === 'SUBMITTED' && (
                <SecondaryButton onClick={() => doAction('approve')}>Approve</SecondaryButton>
              )}
              {canApprove && request.status === 'APPROVED' && (
                <SecondaryButton onClick={() => doAction('effect')}>Effect (execute)</SecondaryButton>
              )}
            </div>
            {(canView || canApprove) && (
              <SecondaryButton onClick={loadAudit}>Load audit timeline</SecondaryButton>
            )}
            {actionMsg && <p className="text-sm mt-1">{actionMsg}</p>}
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
              </tr></thead>
              <tbody>
                {audit.map(a => (
                  <tr key={a.id}>
                    <td className="p-1 border">{a.action}</td>
                    <td className="p-1 border">{a.actor}</td>
                    <td className="p-1 border">{a.actorRole}</td>
                    <td className="p-1 border">{a.occurredAt}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>
    </PostManagementLayout>
  )
}
