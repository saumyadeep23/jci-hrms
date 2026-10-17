import { useState } from 'react'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import type { DriftReportDTO, RpCaseDTO, RpPanelApprovalRequestDTO, RpScoreRecordRequestDTO } from '../../../types/api'

/** Release 08 workflow UI. All authority remains server-side/DB-backed. */
export function RpCaseManagementPage() {
  const { hasPermission } = useAuth(); const [caseId,setCaseId]=useState(''); const [drift,setDrift]=useState<DriftReportDTO[]>([])
  const canCreate=hasPermission('POST_RP_CASE_CREATE'), canView=hasPermission('POST_RP_CASE_VIEW'), canRecord=hasPermission('POST_RP_CASE_RECORD'), canApprove=hasPermission('POST_RP_CASE_APPROVE')
  const driftReport=async()=>{ if(caseId) setDrift((await apiClient.get<DriftReportDTO[]>(`/v1/post-management/rp-cases/${caseId}/drift-report`)).data) }
  return <main className="space-y-5 p-5"><h1 className="text-xl font-semibold">R&amp;P Case Management</h1>
    <p className="rounded border border-amber-300 bg-amber-50 p-3 text-sm">Panels are decision records only. They never change a post or incumbency. Release 13 seniority authority is required before freeze or approval.</p>
    {canCreate && <section aria-label="Maker case creation"><h2>1. Case creation and IST cut-off</h2><p>Maker workflow available. Cut-off is frozen at 23:59:59 IST by the server.</p></section>}
    {canView && <section aria-label="Viewer snapshot and drift review"><h2>2. Frozen vacancy and drift inspection</h2><input aria-label="Case ID" value={caseId} onChange={e=>setCaseId(e.target.value)} /><button onClick={driftReport}>Load drift report</button>{drift.map(d=><div role="status" key={d.postId} className="rounded bg-red-50 p-2">Drift: {d.postCode}: {d.reasons.join(', ')}</div>)}</section>}
    {canRecord && <section aria-label="Recorder score and moderation"><h2>3. Score recording and moderation</h2><p>Recorder permission available. Written 50%, APAR 30%, Service 20%; each component must meet 40% and aggregate 50%. A moderation reason is mandatory.</p></section>}
    {canApprove && <section aria-label="Approver panel review"><h2>4. Panel review and immutable approval</h2><p>Approver permission available. Approved panels expire one year after approval and cannot allocate or mutate a post.</p></section>}
    {!canCreate && !canView && !canRecord && !canApprove && <p>R&amp;P case permission required.</p>}
  </main>
}

export const rpCaseApi = {
  createRpCase: (payload: unknown) => apiClient.post<RpCaseDTO>('/v1/post-management/rp-cases', payload),
  getRpCase: (id: string) => apiClient.get<RpCaseDTO>(`/v1/post-management/rp-cases/${id}`),
  getDriftReport: (id: string) => apiClient.get<DriftReportDTO[]>(`/v1/post-management/rp-cases/${id}/drift-report`),
  recordScores: (id: string, payload: RpScoreRecordRequestDTO) => apiClient.post(`/v1/post-management/rp-cases/${id}/scores`, payload),
  approvePanel: (id: string, payload: RpPanelApprovalRequestDTO) => apiClient.post<RpCaseDTO>(`/v1/post-management/rp-cases/${id}/approve-panel`, payload),
}
