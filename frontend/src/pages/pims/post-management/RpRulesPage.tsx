import { useEffect, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import type {
  RpRuleSetResponse,
  RpRuleSetRequestResponse,
  RpRuleSetStatus,
  RpRuleSetRequestStatus,
  RpPromotionPathPreviewResponse,
  PostMasterDataOption,
} from '../../../types/api'

interface PageResponse<T> {
  content: T[]
  totalElements: number
  totalPages: number
}

const RULE_STATUS_BADGE: Record<RpRuleSetStatus, string> = {
  ACTIVE: 'bg-green-100 text-green-800',
  INACTIVE: 'bg-slate-100 text-slate-600',
}

const REQUEST_STATUS_BADGE: Record<RpRuleSetRequestStatus, string> = {
  SUBMITTED: 'bg-yellow-100 text-yellow-800',
  APPROVED: 'bg-green-100 text-green-800',
  REJECTED: 'bg-red-100 text-red-800',
  WITHDRAWN: 'bg-slate-100 text-slate-600',
  RETURNED: 'bg-orange-100 text-orange-800',
}

type ActiveTab = 'register' | 'requests' | 'preview'

export function RpRulesPage() {
  const { hasPermission } = useAuth()
  const [activeTab, setActiveTab] = useState<ActiveTab>('register')
  const [ruleSets, setRuleSets] = useState<RpRuleSetResponse[]>([])
  const [requests, setRequests] = useState<RpRuleSetRequestResponse[]>([])
  const [loadingRuleSets, setLoadingRuleSets] = useState(true)
  const [loadingRequests, setLoadingRequests] = useState(true)
  const [error, setError] = useState<string | null>(null)

  // Preview state
  const [previewFeederGroupId, setPreviewFeederGroupId] = useState('')
  const [previewTargetGroupId, setPreviewTargetGroupId] = useState('')
  const [previewDepartmentId, setPreviewDepartmentId] = useState('')
  const [previewRoId, setPreviewRoId] = useState('')
  const [previewDpcId, setPreviewDpcId] = useState('')
  const [previewResult, setPreviewResult] = useState<RpPromotionPathPreviewResponse | null>(null)
  const [loadingPreview, setLoadingPreview] = useState(false)

  // Checker action state
  const [actionRequestId, setActionRequestId] = useState<number | null>(null)
  const [actionRemarks, setActionRemarks] = useState('')
  const [actionType, setActionType] = useState<'approve' | 'reject' | 'return' | null>(null)

  const loadRuleSets = () => {
    setLoadingRuleSets(true)
    apiClient
      .get<PageResponse<RpRuleSetResponse>>('/api/v1/post-management/rp-rules/rule-sets?size=100')
      .then((r) => setRuleSets(r.data.content))
      .catch(() => setError('Failed to load R&P promotion rules.'))
      .finally(() => setLoadingRuleSets(false))
  }

  const loadRequests = () => {
    setLoadingRequests(true)
    apiClient
      .get<PageResponse<RpRuleSetRequestResponse>>('/api/v1/post-management/rp-rules/requests?size=100')
      .then((r) => setRequests(r.data.content))
      .catch(() => setError('Failed to load R&P requests.'))
      .finally(() => setLoadingRequests(false))
  }

  useEffect(() => {
    loadRuleSets()
    loadRequests()
  }, [])

  const masterLookup = <T,>(path: string) => async () =>
    (await apiClient.get<T[]>(`/v1/post-management/lookups/${path}`)).data
  const departmentsQuery = useQuery({
    queryKey: ['rp-preview-departments'], queryFn: masterLookup<PostMasterDataOption>('departments'),
    enabled: activeTab === 'preview',
  })
  const regionalOfficesQuery = useQuery({
    queryKey: ['rp-preview-regional-offices'], queryFn: masterLookup<PostMasterDataOption>('regional-offices'),
    enabled: activeTab === 'preview',
  })
  const dpcsQuery = useQuery({
    queryKey: ['rp-preview-dpcs'], queryFn: masterLookup<PostMasterDataOption>('dpcs'),
    enabled: activeTab === 'preview',
  })

  const runPreview = () => {
    if (!previewFeederGroupId || !previewTargetGroupId) return
    setLoadingPreview(true)
    setPreviewResult(null)
    const params = new URLSearchParams({ feederGroupId: previewFeederGroupId, targetGroupId: previewTargetGroupId })
    if (previewDepartmentId) params.set('departmentId', previewDepartmentId)
    if (previewRoId) params.set('roId', previewRoId)
    if (previewDpcId) params.set('dpcId', previewDpcId)
    apiClient
      .get<RpPromotionPathPreviewResponse>(`/api/v1/post-management/rp-rules/preview?${params.toString()}`)
      .then((r) => setPreviewResult(r.data))
      .catch(() => setError('Preview failed.'))
      .finally(() => setLoadingPreview(false))
  }

  const submitCheckerAction = () => {
    if (!actionRequestId || !actionType) return
    const url = `/api/v1/post-management/rp-rules/requests/${actionRequestId}/${actionType}`
    apiClient
      .post(url, { expectedVersion: requests.find((r) => r.id === actionRequestId)?.version, remarks: actionRemarks })
      .then(() => {
        setActionRequestId(null)
        setActionRemarks('')
        setActionType(null)
        loadRequests()
        loadRuleSets()
      })
      .catch(() => setError(`Action '${actionType}' failed.`))
  }

  const doResubmit = (id: number) => {
    apiClient
      .post(`/api/v1/post-management/rp-rules/requests/${id}/resubmit`)
      .then(() => loadRequests())
      .catch(() => setError('Resubmit failed.'))
  }

  const doWithdraw = (id: number) => {
    apiClient
      .post(`/api/v1/post-management/rp-rules/requests/${id}/withdraw`)
      .then(() => loadRequests())
      .catch(() => setError('Withdraw failed.'))
  }

  return (
    <div className="space-y-6">
      {/* Header */}
      <div className="flex items-center justify-between">
        <div>
          <h2 className="text-lg font-semibold text-slate-800">
            R&amp;P Rules: Promotion Path Configuration
          </h2>
          <p className="mt-1 text-sm text-slate-500">
            Configure approved promotion paths between sanctioned scale groups (feeder → target).
            This is configuration only — eligibility screening and selection are not yet automated.
          </p>
          <div className="mt-2 rounded border border-amber-200 bg-amber-50 px-3 py-1.5 text-xs text-amber-800">
            One-step rule: E0 may only be promoted to E1 (the immediate next level in the target group).
            E0→E2 skip is rejected when E1 exists in the target group.
            IN_SITU promotions require feeder and target to be the same sanctioned group.
          </div>
        </div>
        <button
          onClick={() => { loadRuleSets(); loadRequests() }}
          className="rounded border border-slate-200 px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-50"
        >
          Refresh
        </button>
      </div>

      {error && (
        <div className="rounded border border-red-200 bg-red-50 p-3 text-sm text-red-700">
          {error}
          <button className="ml-3 underline" onClick={() => setError(null)}>Dismiss</button>
        </div>
      )}

      {/* Tabs */}
      <div className="flex gap-2 border-b border-slate-200">
        {(['register', 'requests', 'preview'] as ActiveTab[]).map((tab) => (
          <button
            key={tab}
            onClick={() => setActiveTab(tab)}
            className={`border-b-2 px-4 py-2 text-sm font-medium transition-colors ${
              activeTab === tab
                ? 'border-brand-forest text-brand-forest'
                : 'border-transparent text-slate-500 hover:text-slate-700'
            }`}
          >
            {tab === 'register'
              ? `Rule Register (${ruleSets.length})`
              : tab === 'requests'
              ? `Requests (${requests.length})`
              : 'Promotion Preview'}
          </button>
        ))}
      </div>

      {/* Rule Register tab */}
      {activeTab === 'register' && (
        <div>
          {loadingRuleSets ? (
            <div className="py-8 text-center text-sm text-slate-400">Loading rules…</div>
          ) : ruleSets.length === 0 ? (
            <div className="rounded border border-slate-100 bg-slate-50 py-10 text-center text-sm text-slate-400">
              No approved R&amp;P promotion rules yet. Submit a CREATE_RULE request to add one.
            </div>
          ) : (
            <div className="overflow-x-auto">
              <table className="min-w-full divide-y divide-slate-200 text-sm" aria-label="R&P promotion rules">
                <thead className="bg-slate-50">
                  <tr>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Code</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Title</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Cadre</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Feeder Group</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Target Group</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Mode</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Feeder Scales</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Target Scales</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Effective From</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">To</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Status</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {ruleSets.map((r) => (
                    <tr key={r.id} className="hover:bg-slate-50">
                      <td className="px-4 py-2 font-mono text-xs text-slate-700">{r.ruleSetCode}</td>
                      <td className="px-4 py-2 text-slate-800">{r.title}</td>
                      <td className="px-4 py-2 text-slate-600">{r.cadre}</td>
                      <td className="px-4 py-2 font-mono text-xs text-slate-700">{r.feederGroupCode}</td>
                      <td className="px-4 py-2 font-mono text-xs text-slate-700">{r.targetGroupCode}</td>
                      <td className="px-4 py-2">
                        <span className={`rounded px-1.5 py-0.5 text-xs font-medium ${
                          r.promotionMode === 'IN_SITU'
                            ? 'bg-purple-50 text-purple-700'
                            : 'bg-blue-50 text-blue-700'
                        }`}>
                          {r.promotionMode}
                        </span>
                      </td>
                      <td className="px-4 py-2">
                        <div className="flex flex-wrap gap-1">
                          {r.feederScales.map((s) => (
                            <span key={s.id} className="rounded bg-slate-100 px-1.5 py-0.5 text-xs text-slate-700">
                              {s.scaleCode}
                            </span>
                          ))}
                        </div>
                      </td>
                      <td className="px-4 py-2">
                        <div className="flex flex-wrap gap-1">
                          {r.targetScales.map((s) => (
                            <span key={s.id} className="rounded bg-green-50 px-1.5 py-0.5 text-xs text-green-700">
                              {s.scaleCode}
                            </span>
                          ))}
                        </div>
                      </td>
                      <td className="px-4 py-2 text-slate-600">{r.effectiveFrom}</td>
                      <td className="px-4 py-2 text-slate-600">{r.effectiveTo ?? '—'}</td>
                      <td className="px-4 py-2">
                        <span className={`rounded px-2 py-0.5 text-xs font-medium ${RULE_STATUS_BADGE[r.status]}`}>
                          {r.status}
                        </span>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}

      {/* Requests tab */}
      {activeTab === 'requests' && (
        <div className="space-y-4">
          {loadingRequests ? (
            <div className="py-8 text-center text-sm text-slate-400">Loading requests…</div>
          ) : requests.length === 0 ? (
            <div className="rounded border border-slate-100 bg-slate-50 py-10 text-center text-sm text-slate-400">
              No R&amp;P requests found.
            </div>
          ) : (
            <div className="overflow-x-auto">
              <table className="min-w-full divide-y divide-slate-200 text-sm" aria-label="R&P rule-set requests">
                <thead className="bg-slate-50">
                  <tr>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Request #</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Type</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Target Rule</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Proposed Title</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Mode</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Submitted By</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Status</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Review Remarks</th>
                    <th className="px-4 py-2 text-left font-medium text-slate-600">Actions</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {requests.map((req) => (
                    <tr key={req.id} className="hover:bg-slate-50">
                      <td className="px-4 py-2 font-mono text-xs text-slate-700">{req.requestNumber}</td>
                      <td className="px-4 py-2 text-slate-600">{req.requestType.replace(/_/g, ' ')}</td>
                      <td className="px-4 py-2 font-mono text-xs text-slate-600">
                        {req.targetRuleSetCode ?? '—'}
                      </td>
                      <td className="px-4 py-2 text-slate-800">{req.proposedTitle ?? '—'}</td>
                      <td className="px-4 py-2 text-slate-600">
                        {req.proposedPromotionMode ?? '—'}
                      </td>
                      <td className="px-4 py-2 text-slate-600">{req.submittedBy ?? '—'}</td>
                      <td className="px-4 py-2">
                        <span className={`rounded px-2 py-0.5 text-xs font-medium ${REQUEST_STATUS_BADGE[req.status]}`}>
                          {req.status}
                        </span>
                      </td>
                      <td className="px-4 py-2 text-sm text-slate-600">
                        {req.status === 'RETURNED' || req.status === 'REJECTED' ? (
                          <span className="text-orange-700">{req.reviewRemarks ?? '—'}</span>
                        ) : '—'}
                      </td>
                      <td className="px-4 py-2">
                        <div className="flex gap-1">
                          {/* Checker actions */}
                          {req.status === 'SUBMITTED' && hasPermission('POST_RP_APPROVE') && (
                            <>
                              <button
                                onClick={() => { setActionRequestId(req.id); setActionType('approve'); setActionRemarks('') }}
                                className="rounded border border-green-300 px-2 py-1 text-xs font-medium text-green-700 hover:bg-green-50"
                              >
                                Approve
                              </button>
                              <button
                                onClick={() => { setActionRequestId(req.id); setActionType('reject'); setActionRemarks('') }}
                                className="rounded border border-red-300 px-2 py-1 text-xs font-medium text-red-700 hover:bg-red-50"
                              >
                                Reject
                              </button>
                              <button
                                onClick={() => { setActionRequestId(req.id); setActionType('return'); setActionRemarks('') }}
                                className="rounded border border-orange-300 px-2 py-1 text-xs font-medium text-orange-700 hover:bg-orange-50"
                              >
                                Return
                              </button>
                            </>
                          )}
                          {/* Maker actions */}
                          {req.status === 'RETURNED' && hasPermission('POST_RP_SUBMIT') && (
                            <button
                              onClick={() => doResubmit(req.id)}
                              className="rounded border border-slate-300 px-2 py-1 text-xs font-medium text-slate-700 hover:bg-slate-50"
                            >
                              Resubmit
                            </button>
                          )}
                          {req.status === 'SUBMITTED' && hasPermission('POST_RP_SUBMIT') && (
                            <button
                              onClick={() => doWithdraw(req.id)}
                              className="rounded border border-slate-300 px-2 py-1 text-xs font-medium text-slate-700 hover:bg-slate-50"
                            >
                              Withdraw
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          {/* Inline checker action dialog */}
          {actionRequestId !== null && actionType !== null && (
            <div className="rounded border border-slate-200 bg-slate-50 p-4 space-y-3">
              <p className="text-sm font-medium text-slate-700 capitalize">
                {actionType} request #{requests.find((r) => r.id === actionRequestId)?.requestNumber}
              </p>
              {(actionType === 'reject' || actionType === 'return') && (
                <textarea
                  value={actionRemarks}
                  onChange={(e) => setActionRemarks(e.target.value)}
                  placeholder="Remarks (required for reject/return)"
                  rows={2}
                  className="w-full rounded border border-slate-300 px-3 py-2 text-sm focus:outline-none focus:ring-1 focus:ring-brand-forest"
                />
              )}
              {actionType === 'approve' && (
                <textarea
                  value={actionRemarks}
                  onChange={(e) => setActionRemarks(e.target.value)}
                  placeholder="Approval remarks (optional)"
                  rows={2}
                  className="w-full rounded border border-slate-300 px-3 py-2 text-sm focus:outline-none focus:ring-1 focus:ring-brand-forest"
                />
              )}
              <div className="flex gap-2">
                <button
                  onClick={submitCheckerAction}
                  className="rounded bg-brand-forest px-3 py-1.5 text-sm font-medium text-white hover:opacity-90"
                >
                  Confirm {actionType}
                </button>
                <button
                  onClick={() => { setActionRequestId(null); setActionType(null); setActionRemarks('') }}
                  className="rounded border border-slate-300 px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-100"
                >
                  Cancel
                </button>
              </div>
            </div>
          )}
        </div>
      )}

      {/* Preview tab */}
      {activeTab === 'preview' && (
        <div className="space-y-4">
          <div className="rounded border border-blue-100 bg-blue-50 px-4 py-3 text-sm text-blue-800">
            Read-only diagnostic — does an approved R&amp;P rule cover this promotion path?
            Enter the sanctioned group IDs and, where applicable, one organisational scope. Leaving all scopes empty searches organisation-wide rules only. No promotion transaction is created.
          </div>
          <div className="flex flex-wrap items-end gap-3">
            <div>
              <label className="block text-xs font-medium text-slate-600 mb-1">Feeder Group ID</label>
              <input
                type="number"
                value={previewFeederGroupId}
                onChange={(e) => setPreviewFeederGroupId(e.target.value)}
                className="rounded border border-slate-300 px-2 py-1.5 text-sm w-32 focus:outline-none focus:ring-1 focus:ring-brand-forest"
                placeholder="e.g. 1"
              />
            </div>
            <div>
              <label htmlFor="rp-preview-department" className="block text-xs font-medium text-slate-600 mb-1">Department scope</label>
              <select id="rp-preview-department" value={previewDepartmentId}
                onChange={(e) => { setPreviewDepartmentId(e.target.value); setPreviewRoId(''); setPreviewDpcId('') }}
                className="rounded border border-slate-300 px-2 py-1.5 text-sm w-48 focus:outline-none focus:ring-1 focus:ring-brand-forest">
                <option value="">Organisation-wide</option>
                {(Array.isArray(departmentsQuery.data) ? departmentsQuery.data : []).map((d) => <option key={d.id} value={d.id}>{d.label}</option>)}
              </select>
            </div>
            <div>
              <label htmlFor="rp-preview-ro" className="block text-xs font-medium text-slate-600 mb-1">Regional Office scope</label>
              <select id="rp-preview-ro" value={previewRoId}
                onChange={(e) => { setPreviewRoId(e.target.value); setPreviewDepartmentId(''); setPreviewDpcId('') }}
                className="rounded border border-slate-300 px-2 py-1.5 text-sm w-48 focus:outline-none focus:ring-1 focus:ring-brand-forest">
                <option value="">Organisation-wide</option>
                {(Array.isArray(regionalOfficesQuery.data) ? regionalOfficesQuery.data : []).map((ro) => <option key={ro.id} value={ro.id}>{ro.label}</option>)}
              </select>
            </div>
            <div>
              <label htmlFor="rp-preview-dpc" className="block text-xs font-medium text-slate-600 mb-1">DPC scope</label>
              <select id="rp-preview-dpc" value={previewDpcId}
                onChange={(e) => { setPreviewDpcId(e.target.value); setPreviewDepartmentId(''); setPreviewRoId('') }}
                className="rounded border border-slate-300 px-2 py-1.5 text-sm w-48 focus:outline-none focus:ring-1 focus:ring-brand-forest">
                <option value="">Organisation-wide</option>
                {(Array.isArray(dpcsQuery.data) ? dpcsQuery.data : []).map((dpc) => <option key={dpc.id} value={dpc.id}>{dpc.label}</option>)}
              </select>
            </div>
            <div>
              <label className="block text-xs font-medium text-slate-600 mb-1">Target Group ID</label>
              <input
                type="number"
                value={previewTargetGroupId}
                onChange={(e) => setPreviewTargetGroupId(e.target.value)}
                className="rounded border border-slate-300 px-2 py-1.5 text-sm w-32 focus:outline-none focus:ring-1 focus:ring-brand-forest"
                placeholder="e.g. 2"
              />
            </div>
            <button
              onClick={runPreview}
              disabled={!previewFeederGroupId || !previewTargetGroupId || loadingPreview}
              className="rounded bg-brand-forest px-4 py-1.5 text-sm font-medium text-white hover:opacity-90 disabled:opacity-50"
            >
              {loadingPreview ? 'Checking…' : 'Check Path'}
            </button>
          </div>

          {previewResult && (
            <div className="rounded border border-slate-200 bg-white p-4 space-y-3">
              <div className="flex items-center gap-2">
                <span className={`rounded px-2 py-0.5 text-sm font-semibold ${
                  previewResult.pathExists ? 'bg-green-100 text-green-800' : 'bg-red-100 text-red-800'
                }`}>
                  {previewResult.pathExists ? 'Path Exists' : 'No Approved Path'}
                </span>
                {previewResult.ruleSetCode && (
                  <span className="font-mono text-xs text-slate-600">{previewResult.ruleSetCode}</span>
                )}
              </div>

              {previewResult.ruleSetTitle && (
                <p className="text-sm text-slate-700">{previewResult.ruleSetTitle}</p>
              )}

              <div className="grid grid-cols-2 gap-3 text-sm">
                <div>
                  <span className="text-slate-500">Promotion Mode: </span>
                  <span className="font-medium text-slate-800">{previewResult.promotionMode ?? '—'}</span>
                </div>
                <div>
                  <span className="text-slate-500">Effective: </span>
                  <span className="font-medium text-slate-800">
                    {previewResult.ruleEffectiveFrom ?? '—'}
                    {previewResult.ruleEffectiveTo ? ` → ${previewResult.ruleEffectiveTo}` : ''}
                  </span>
                </div>
                <div>
                  <span className="text-slate-500">Target Scale Permitted: </span>
                  <span className={`font-medium ${previewResult.targetScalePermitted ? 'text-green-700' : 'text-red-700'}`}>
                    {previewResult.targetScalePermitted ? 'Yes' : 'No'}
                  </span>
                </div>
                <div>
                  <span className="text-slate-500">Target Group Capacity: </span>
                  <span className="font-medium text-slate-800">
                    {previewResult.targetGroupSanctionedCount} sanctioned,{' '}
                    {previewResult.targetGroupSeatsActive} active,{' '}
                    <span className={previewResult.targetGroupSeatsVacant > 0 ? 'text-green-700' : 'text-red-700'}>
                      {previewResult.targetGroupSeatsVacant} vacant
                    </span>
                  </span>
                </div>
              </div>

              {previewResult.rejectionReasons.length > 0 && (
                <div className="rounded border border-red-100 bg-red-50 p-3">
                  <p className="text-xs font-medium text-red-700 mb-1">Rejection reasons:</p>
                  <ul className="list-disc list-inside text-xs text-red-700 space-y-0.5">
                    {previewResult.rejectionReasons.map((r, i) => (
                      <li key={i}>{r}</li>
                    ))}
                  </ul>
                </div>
              )}

              <p className="text-xs text-slate-400 italic">
                This preview does not create a promotion transaction. Eligibility screening and selection are not yet automated.
              </p>
            </div>
          )}
        </div>
      )}
    </div>
  )
}
