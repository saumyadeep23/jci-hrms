import { useState } from 'react'
import { useTravelClasses, canonicalCategory, canonicalTravelClass } from '../../lib/travelClasses'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { useToast } from '../../components/common/ToastProvider'
import { describeApiErrorList } from '../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import type {
  EmployeeTadaEntitlementResponse,
  Page,
  TadaChangeAction,
  TadaChangeRequestRequest,
  TadaChangeRequestResponse,
  TadaJourneyEntitlementResponse,
  TadaMasterChangeStatus,
  TadaPolicySummaryResponse,
  TadaPolicyRuleCatalogResponse,
} from '../../types/api'

const BASE = '/v1/tada-master'
type Tab = 'duration' | 'localTour' | 'outstation' | 'road' | 'journey' | 'policy' | 'requests' | 'preview'

const TAB_LABEL: Record<Tab, string> = {
  duration: 'DA Duration Rules',
  localTour: 'Local Tour Entitlement',
  outstation: 'Outstation Entitlement',
  road: 'Road Entitlement',
  journey: 'Journey Entitlement',
  policy: 'Policy Header / Reference',
  requests: 'Change Requests',
  preview: 'Employee Preview',
}

function statusTone(status: TadaMasterChangeStatus): 'success' | 'warning' | 'danger' | 'neutral' | 'brand' {
  if (status === 'PUBLISHED') return 'success'
  if (status === 'REJECTED') return 'danger'
  if (status === 'DRAFT') return 'neutral'
  return 'warning'
}

function tomorrow(): string {
  const d = new Date()
  d.setDate(d.getDate() + 1)
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

/** Read-only governance-gap note shown on every category with no maker-checker support yet. */
function ReadOnlyGapNote() {
  return (
    <p className="mt-2 text-xs text-amber-700">
      Read-only: no maker-checker governance exists yet for this policy category. This is a known
      gap, not an oversight - building it is tracked separately.
    </p>
  )
}

export function TadaPolicyGovernancePage() {
  const [tab, setTab] = useState<Tab>('journey')
  const [proposal, setProposal] = useState<ProposalSeed | null>(null)
  const [policyId, setPolicyId] = useState<number | null>(null)

  const policiesQuery = useQuery({ queryKey: ['tada-policies'], queryFn: async () => (await apiClient.get<TadaPolicySummaryResponse[]>(`${BASE}/policies`)).data })
  const effectivePolicyId = policyId ?? policiesQuery.data?.[0]?.id ?? null
  const catalogQuery = useQuery({
    queryKey: ['tada-policy-rules', effectivePolicyId],
    queryFn: async () => (await apiClient.get<TadaPolicyRuleCatalogResponse>(`${BASE}/policies/${effectivePolicyId}/rules`)).data,
    enabled: effectivePolicyId != null,
  })
  const requestsQuery = useQuery({ queryKey: ['tada-requests'], queryFn: async () => (await apiClient.get<Page<TadaChangeRequestResponse>>(`${BASE}/requests`, { params: { size: 100 } })).data })

  const activePolicy = (policiesQuery.data ?? []).find((p) => p.id === effectivePolicyId)
  const pending = (requestsQuery.data?.content ?? []).filter((r) => r.status === 'SUBMITTED' || r.status === 'VERIFIED')
  const upcoming = pending.filter((r) => r.effectiveFrom > new Date().toISOString().slice(0, 10))

  return (
    <div>
      <PageHeader title="TA/DA Policy & Entitlement" description="The authoritative TA/DA policy source is five rule tables: DA Duration, Local Tour, Outstation, Road, and Journey Entitlement. Journey Entitlement changes go through maker-checker; the others are read-only until that governance is built." />

      <div className="mb-6 grid gap-3 sm:grid-cols-3">
        <Card><dt className="text-xs text-slate-400">Policy</dt><dd className="text-lg font-semibold text-slate-800">{activePolicy?.policyCode ?? '-'}</dd></Card>
        <Card><dt className="text-xs text-slate-400">Pending Approvals</dt><dd className="text-2xl font-semibold text-slate-800">{pending.length}</dd></Card>
        <Card><dt className="text-xs text-slate-400">Pending Changes With a Future Effective Date</dt><dd className="text-2xl font-semibold text-slate-800">{upcoming.length}</dd></Card>
      </div>

      {policiesQuery.data && policiesQuery.data.length > 0 && (
        <div className="mb-4">
          <select aria-label="Policy" className="rounded border border-slate-300 px-3 py-2 text-sm" value={effectivePolicyId ?? ''} onChange={(e) => setPolicyId(Number(e.target.value))}>
            {policiesQuery.data.map((p) => <option key={p.id} value={p.id}>{p.policyCode} - {p.policyName}</option>)}
          </select>
        </div>
      )}

      <div className="mb-4 flex flex-wrap gap-2 border-b border-slate-200">
        {(Object.keys(TAB_LABEL) as Tab[]).map((t) => (
          <button key={t} type="button" onClick={() => setTab(t)}
            className={`px-3 py-2 text-sm font-medium ${tab === t ? 'border-b-2 border-brand-forest text-brand-forest' : 'text-slate-500'}`}>
            {TAB_LABEL[t]}
          </button>
        ))}
      </div>

      {proposal && <ProposalForm seed={proposal} onClose={() => setProposal(null)} />}

      {policiesQuery.isLoading && <LoadingState />}
      {policiesQuery.isError && <ErrorState message="Could not load TA/DA policies." />}
      {policiesQuery.data && policiesQuery.data.length === 0 && <EmptyState message="No TA/DA policy headers are configured." />}

      {effectivePolicyId != null && (
        <>
          {tab === 'duration' && <DurationRulesTab catalogQuery={catalogQuery} />}
          {tab === 'localTour' && <LocalTourRulesTab catalogQuery={catalogQuery} />}
          {tab === 'outstation' && <OutstationRulesTab catalogQuery={catalogQuery} />}
          {tab === 'road' && <RoadRulesTab catalogQuery={catalogQuery} />}
          {tab === 'journey' && <JourneyEntitlementTab catalogQuery={catalogQuery} onPropose={setProposal} />}
        </>
      )}
      {tab === 'policy' && <PolicyHeaderTab policies={policiesQuery.data ?? []} />}
      {tab === 'requests' && <RequestsTab />}
      {tab === 'preview' && <PreviewTab />}
    </div>
  )
}

// ---- Shared catalog-query type ------------------------------------------------------------

type CatalogQuery = ReturnType<typeof useQuery<TadaPolicyRuleCatalogResponse>>

// ---- DA Duration Rules (read-only) ----------------------------------------------------------

function DurationRulesTab({ catalogQuery }: { catalogQuery: CatalogQuery }) {
  if (catalogQuery.isLoading) return <LoadingState />
  if (catalogQuery.isError) return <ErrorState message="Could not load DA duration rules." />
  const rows = catalogQuery.data?.durationRules ?? []
  return (
    <div className="space-y-3">
      {rows.length === 0 ? <EmptyState message="No DA duration rules are configured under this policy." /> : rows.map((r) => (
        <Card key={r.id}>
          <div className="flex flex-wrap items-start justify-between gap-2">
            <div>
              <h3 className="text-sm font-semibold text-slate-800">Applies to: {r.applicableTo}</h3>
              <p className="mt-1 text-sm text-slate-600">
                Duration: {r.minMinutes != null ? `${r.minInclusive ? '≥' : '>'} ${r.minMinutes} min` : 'no lower bound'}
                {r.maxMinutes != null ? ` and ${r.maxInclusive ? '≤' : '<'} ${r.maxMinutes} min` : ''}
              </p>
              <p className="text-sm text-slate-600">DA Percentage: <b>{r.ratePercent}%</b></p>
              <p className="mt-1 text-xs text-slate-500">{r.sourceCondition}</p>
            </div>
            <Badge tone={r.active ? 'success' : 'neutral'}>{r.active ? 'Active' : 'Inactive'}</Badge>
          </div>
        </Card>
      ))}
      <ReadOnlyGapNote />
    </div>
  )
}

// ---- Local Tour Entitlement (read-only) -----------------------------------------------------

function LocalTourRulesTab({ catalogQuery }: { catalogQuery: CatalogQuery }) {
  if (catalogQuery.isLoading) return <LoadingState />
  if (catalogQuery.isError) return <ErrorState message="Could not load local tour entitlement." />
  const rows = catalogQuery.data?.localTourRules ?? []
  return (
    <div className="space-y-3">
      {rows.length === 0 ? <EmptyState message="No local tour entitlement rows are configured under this policy." /> : rows.map((r) => (
        <Card key={r.id}>
          <div className="flex flex-wrap items-start justify-between gap-2">
            <div>
              <h3 className="text-sm font-semibold text-slate-800">Pay Scale: {r.scaleCode}</h3>
              <p className="mt-1 text-sm text-slate-600">Minimum distance: {r.minimumDistanceKm} km</p>
              <p className="text-sm text-slate-600">Daily rate: {r.rateBasis}{r.dailyRate != null ? ` · ₹${r.dailyRate.toFixed(2)} / day` : ''}</p>
              {r.conditions && <p className="mt-1 text-xs text-slate-500">{r.conditions}</p>}
            </div>
            <Badge tone={r.active ? 'success' : 'neutral'}>{r.active ? 'Active' : 'Inactive'}</Badge>
          </div>
        </Card>
      ))}
      <ReadOnlyGapNote />
    </div>
  )
}

// ---- Outstation Entitlement (read-only) -----------------------------------------------------

function OutstationRulesTab({ catalogQuery }: { catalogQuery: CatalogQuery }) {
  if (catalogQuery.isLoading) return <LoadingState />
  if (catalogQuery.isError) return <ErrorState message="Could not load outstation entitlement." />
  const rows = catalogQuery.data?.outstationRules ?? []
  return (
    <div className="space-y-3">
      {rows.length === 0 ? <EmptyState message="No outstation entitlement rows are configured under this policy." /> : rows.map((r) => (
        <Card key={r.id}>
          <div className="flex flex-wrap items-start justify-between gap-2">
            <div>
              <h3 className="text-sm font-semibold text-slate-800">Pay Scale: {r.scaleCode} · City Category: {r.cityCategory}</h3>
              <p className="mt-1 text-sm text-slate-600">Room Rent: {r.roomRentBasis}{r.roomRentAmount != null ? ` · ₹${r.roomRentAmount.toFixed(2)}` : ''}</p>
              <p className="text-sm text-slate-600">Daily Allowance: {r.daBasis}{r.daAmount != null ? ` · ₹${r.daAmount.toFixed(2)}` : ''}</p>
              {r.conditions && <p className="mt-1 text-xs text-slate-500">{r.conditions}</p>}
            </div>
            <Badge tone={r.active ? 'success' : 'neutral'}>{r.active ? 'Active' : 'Inactive'}</Badge>
          </div>
        </Card>
      ))}
      <ReadOnlyGapNote />
    </div>
  )
}

// ---- Road Entitlement (read-only) -----------------------------------------------------------

function RoadRulesTab({ catalogQuery }: { catalogQuery: CatalogQuery }) {
  if (catalogQuery.isLoading) return <LoadingState />
  if (catalogQuery.isError) return <ErrorState message="Could not load road entitlement." />
  const rows = catalogQuery.data?.roadRules ?? []
  return (
    <div className="space-y-3">
      {rows.length === 0 ? <EmptyState message="No road entitlement rows are configured under this policy." /> : rows.map((r) => (
        <Card key={r.id}>
          <div className="flex flex-wrap items-start justify-between gap-2">
            <div>
              <h3 className="text-sm font-semibold text-slate-800">Pay Scale: {r.scaleCode} · Vehicle: {r.vehicleType}</h3>
              <p className="mt-1 text-sm text-slate-600">Fare basis: {r.fareBasis}</p>
              <p className="text-sm text-slate-600">Rate: {r.ratePerKm != null ? `₹${r.ratePerKm.toFixed(2)} / km` : '-'} · Max: {r.maxAmount != null ? `₹${r.maxAmount.toFixed(2)}` : '-'}</p>
              {r.conditions && <p className="mt-1 text-xs text-slate-500">{r.conditions}</p>}
            </div>
            <Badge tone={r.admissible ? 'success' : 'danger'}>{r.admissible ? 'Admissible' : 'Not admissible'}</Badge>
          </div>
        </Card>
      ))}
      <ReadOnlyGapNote />
    </div>
  )
}

// ---- Journey Entitlement (read-only display + existing maker-checker) ------------------------

function JourneyEntitlementTab({ catalogQuery, onPropose }: { catalogQuery: CatalogQuery; onPropose: (seed: ProposalSeed) => void }) {
  if (catalogQuery.isLoading) return <LoadingState />
  if (catalogQuery.isError) return <ErrorState message="Could not load journey entitlement rows." />
  const rows = catalogQuery.data?.journeyRules ?? []
  return (
    <div className="space-y-3">
      {rows.length === 0 ? <EmptyState message="No journey entitlement rows under this policy." /> : (
        <Card>
          <table className="min-w-full text-left text-sm">
            <thead className="bg-slate-50 text-xs text-slate-500">
              <tr><th className="p-2">Grade</th><th className="p-2">Mode</th><th className="p-2">Category</th><th className="p-2">Travel Class</th><th className="p-2">Fare Limit</th><th className="p-2">Admissible</th><th className="p-2" /></tr>
            </thead>
            <tbody>
              {rows.map((row) => (
                <tr key={row.id} className="border-t border-slate-100">
                  <td className="p-2">{row.scaleCode}</td>
                  <td className="p-2">{row.journeyMode}</td>
                  <td className="p-2">{canonicalCategory(row.travelCategory)}</td>
                  <td className="p-2">{row.classLabel ?? row.classCode ?? '-'}</td>
                  <td className="p-2">{row.fareLimit != null ? `₹${row.fareLimit.toFixed(2)}` : '-'}</td>
                  <td className="p-2"><Badge tone={row.admissible ? 'success' : 'neutral'}>{row.admissible ? 'Yes' : 'No'}</Badge></td>
                  <td className="p-2 text-right">
                    <div className="flex justify-end gap-2">
                      <SecondaryButton onClick={() => onPropose({ action: 'AMEND', targetEntitlementId: row.id, current: row })}>Amend</SecondaryButton>
                      <SecondaryButton onClick={() => onPropose({ action: 'REVOKE', targetEntitlementId: row.id, current: row })}>Revoke</SecondaryButton>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      )}
    </div>
  )
}

// ---- Policy Header / Reference (read-only) ---------------------------------------------------

function PolicyHeaderTab({ policies }: { policies: TadaPolicySummaryResponse[] }) {
  return (
    <div className="space-y-3">
      <Card>
        <p className="text-xs text-slate-500">Policy scope, authority and effective period are reference data. No safe header-edit workflow exists in the current schema, so these are intentionally read-only.</p>
      </Card>
      {policies.length === 0 ? <EmptyState message="No TA/DA policy headers are configured." /> : policies.map((p) => (
        <Card key={p.id}>
          <div className="flex flex-wrap justify-between gap-2">
            <div>
              <h3 className="font-semibold text-slate-800">{p.policyCode} — {p.policyName}</h3>
              <p className="mt-1 text-sm text-slate-600">Applicability: {p.scope} · Authority: {p.approvalReference}</p>
              <p className="text-sm text-slate-600">Effective: {p.effectiveFrom}{p.effectiveTo ? ` to ${p.effectiveTo}` : ' onward'} · Version {p.version}</p>
            </div>
            <Badge tone={p.status === 'ACTIVE' ? 'success' : 'neutral'}>{p.status}</Badge>
          </div>
        </Card>
      ))}
    </div>
  )
}

// ---- Change Requests (maker-checker, journey entitlement only) -------------------------------

function RequestsTab() {
  const { employeeId } = useAuth()
  const { show } = useToast()
  const qc = useQueryClient()
  const [statusFilter, setStatusFilter] = useState<TadaMasterChangeStatus | ''>('')
  const requestsQuery = useQuery({
    queryKey: ['tada-requests', statusFilter],
    queryFn: async () => (await apiClient.get<Page<TadaChangeRequestResponse>>(`${BASE}/requests`, { params: { size: 100, status: statusFilter || undefined } })).data,
  })

  const invalidate = () => { qc.invalidateQueries({ queryKey: ['tada-requests'] }); qc.invalidateQueries({ queryKey: ['tada-policy-rules'] }) }
  const submit = useMutation({ mutationFn: async (id: number) => (await apiClient.post(`${BASE}/requests/${id}/submit`)).data, onSuccess: () => { show({ tone: 'success', message: 'Request submitted for verification.' }); invalidate() }, onError: (e) => show({ tone: 'error', message: describeApiErrorList(e, 'Could not submit the request.').join(' ') }) })
  const verify = useMutation({ mutationFn: async (id: number) => (await apiClient.post(`${BASE}/requests/${id}/verify`, { remarks: 'Verified against proposed values.' })).data, onSuccess: () => { show({ tone: 'success', message: 'Request verified.' }); invalidate() }, onError: (e) => show({ tone: 'error', message: describeApiErrorList(e, 'Could not verify the request.').join(' ') }) })
  const publish = useMutation({ mutationFn: async (id: number) => (await apiClient.post(`${BASE}/requests/${id}/publish`, { remarks: 'Published.' })).data, onSuccess: () => { show({ tone: 'success', message: 'Request published - it is now authoritative.' }); invalidate() }, onError: (e) => show({ tone: 'error', message: describeApiErrorList(e, 'Could not publish the request.').join(' ') }) })
  const reject = useMutation({ mutationFn: async (id: number) => (await apiClient.post(`${BASE}/requests/${id}/reject`, { remarks: 'Rejected.' })).data, onSuccess: () => { show({ tone: 'success', message: 'Request rejected.' }); invalidate() }, onError: (e) => show({ tone: 'error', message: describeApiErrorList(e, 'Could not reject the request.').join(' ') }) })

  if (requestsQuery.isLoading) return <LoadingState />
  if (requestsQuery.isError) return <ErrorState message="Could not load change requests." />
  const rows = requestsQuery.data?.content ?? []

  return (
    <div className="space-y-3">
      <select aria-label="Status filter" className="rounded border border-slate-300 px-3 py-2 text-sm" value={statusFilter} onChange={(e) => setStatusFilter(e.target.value as TadaMasterChangeStatus | '')}>
        <option value="">All statuses</option>
        {(['DRAFT', 'SUBMITTED', 'VERIFIED', 'PUBLISHED', 'REJECTED'] as TadaMasterChangeStatus[]).map((s) => <option key={s} value={s}>{s}</option>)}
      </select>
      {rows.length === 0 ? <EmptyState message="No change requests match." /> : rows.map((r) => {
        const isOwnSubmission = r.submittedBy != null && employeeId === r.submittedBy
        return (
          <Card key={r.id}>
            <div className="flex flex-wrap items-start justify-between gap-2">
              <div>
                <h3 className="text-sm font-semibold text-slate-800"><b>{r.requestNumber}</b> <span className="font-normal text-slate-500">· Journey Entitlement · {r.action}</span></h3>
                <p className="text-xs text-slate-500">Effective from {r.effectiveFrom} · {r.justification}</p>
              </div>
              <Badge tone={statusTone(r.status)}>{r.status}</Badge>
            </div>
            <table className="mt-3 min-w-full text-left text-xs" aria-label="Current versus proposed values">
              <thead className="bg-slate-50 text-slate-500"><tr><th className="p-2">Field</th><th className="p-2">Current</th><th className="p-2">Proposed</th></tr></thead>
              <tbody>
                {Object.keys(r.proposedPayload.proposed ?? {}).map((key) => (
                  <tr key={key} className="border-t border-slate-100">
                    <td className="p-2">{key}</td>
                    <td className="p-2">{String(r.proposedPayload.previous?.[key] ?? '-')}</td>
                    <td className="p-2 font-semibold">{String(r.proposedPayload.proposed[key])}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            <div className="mt-3 flex flex-wrap gap-2">
              {r.status === 'DRAFT' && r.createdBy === employeeId && <PrimaryButton onClick={() => submit.mutate(r.id)}>Submit</PrimaryButton>}
              {r.status === 'SUBMITTED' && !isOwnSubmission && <PrimaryButton onClick={() => verify.mutate(r.id)}>Verify</PrimaryButton>}
              {r.status === 'VERIFIED' && !isOwnSubmission && <PrimaryButton onClick={() => publish.mutate(r.id)}>Publish</PrimaryButton>}
              {(r.status === 'SUBMITTED' || r.status === 'VERIFIED') && !isOwnSubmission && <SecondaryButton onClick={() => reject.mutate(r.id)}>Reject</SecondaryButton>}
              {(r.status === 'SUBMITTED' || r.status === 'VERIFIED') && isOwnSubmission && <p className="text-xs text-slate-400">Awaiting a different reviewer - you cannot verify/publish/reject your own submission.</p>}
            </div>
          </Card>
        )
      })}
    </div>
  )
}

// ---- Employee Preview (HR-only, same resolution service as ESS) ------------------------------

function PreviewTab() {
  const [employeeIdInput, setEmployeeIdInput] = useState('')
  const [lookupId, setLookupId] = useState<number | null>(null)
  const previewQuery = useQuery({
    queryKey: ['tada-employee-preview', lookupId],
    queryFn: async () => (await apiClient.get<EmployeeTadaEntitlementResponse>(`${BASE}/employees/${lookupId}/preview`)).data,
    enabled: lookupId != null,
  })

  return (
    <div className="space-y-3">
      <form className="flex gap-2" onSubmit={(e) => { e.preventDefault(); setLookupId(Number(employeeIdInput)) }}>
        <input aria-label="Employee id" className="rounded border border-slate-300 px-3 py-2 text-sm" placeholder="Employee ID" value={employeeIdInput} onChange={(e) => setEmployeeIdInput(e.target.value)} />
        <PrimaryButton type="submit" disabled={!employeeIdInput.trim()}>Preview</PrimaryButton>
      </form>
      {previewQuery.isLoading && <LoadingState />}
      {previewQuery.isError && <ErrorState message="Could not load this employee's entitlement." />}
      {previewQuery.data && (
        <Card>
          <p className="text-sm text-slate-700">Designation: <b>{previewQuery.data.designationTitle ?? '-'}</b> · Pay Scale: <b>{previewQuery.data.scaleCode ?? '-'}</b> · City Class: <b>{previewQuery.data.regionalOfficeCityClass ?? '-'}</b></p>
          {previewQuery.data.policy && (
            <p className="mt-1 text-xs text-slate-500">Policy {previewQuery.data.policy.policyCode} ({previewQuery.data.policy.policyName})</p>
          )}
          {previewQuery.data.journeyEntitlements.length > 0 && (
            <div className="mt-3">
              <h4 className="text-xs font-semibold text-slate-600">Journey Entitlement</h4>
              <ul className="mt-1 list-inside list-disc text-sm text-slate-600">
                {previewQuery.data.journeyEntitlements.map((j) => <li key={j.id}>{j.journeyMode} / {j.travelCategory}: {j.admissible ? (j.classLabel ?? j.classCode ?? 'admissible') : 'not admissible'}</li>)}
              </ul>
            </div>
          )}
          {previewQuery.data.roadEntitlements.length > 0 && (
            <div className="mt-3">
              <h4 className="text-xs font-semibold text-slate-600">Road Entitlement</h4>
              <ul className="mt-1 list-inside list-disc text-sm text-slate-600">
                {previewQuery.data.roadEntitlements.map((r) => <li key={r.id}>{r.vehicleType}: {r.admissible ? 'admissible' : 'not admissible'}</li>)}
              </ul>
            </div>
          )}
          {previewQuery.data.localTourEntitlements.length > 0 && (
            <div className="mt-3">
              <h4 className="text-xs font-semibold text-slate-600">Local Tour Entitlement</h4>
              <ul className="mt-1 list-inside list-disc text-sm text-slate-600">
                {previewQuery.data.localTourEntitlements.map((r) => <li key={r.id}>Min {r.minimumDistanceKm} km · {r.rateBasis}</li>)}
              </ul>
            </div>
          )}
          {previewQuery.data.outstationEntitlements.length > 0 && (
            <div className="mt-3">
              <h4 className="text-xs font-semibold text-slate-600">Outstation Entitlement</h4>
              <ul className="mt-1 list-inside list-disc text-sm text-slate-600">
                {previewQuery.data.outstationEntitlements.map((r) => <li key={r.id}>{r.cityCategory}: {r.roomRentBasis} / {r.daBasis}</li>)}
              </ul>
            </div>
          )}
          {previewQuery.data.durationRules.length > 0 && (
            <div className="mt-3">
              <h4 className="text-xs font-semibold text-slate-600">DA Duration Rules</h4>
              <ul className="mt-1 list-inside list-disc text-sm text-slate-600">
                {previewQuery.data.durationRules.map((r) => <li key={r.id}>{r.applicableTo}: {r.ratePercent}%</li>)}
              </ul>
            </div>
          )}
          {previewQuery.data.notes.length > 0 && (
            <ul className="mt-3 list-inside list-disc text-xs text-slate-400">
              {previewQuery.data.notes.map((n) => <li key={n}>{n}</li>)}
            </ul>
          )}
        </Card>
      )}
    </div>
  )
}

// ---- Proposal form (journey entitlement AMEND/REVOKE only) -----------------------------------

interface ProposalSeed {
  action: TadaChangeAction
  targetEntitlementId: number
  current: TadaJourneyEntitlementResponse
}

function ProposalForm({ seed, onClose }: { seed: ProposalSeed; onClose: () => void }) {
  const { show } = useToast()
  const qc = useQueryClient()

  const [admissible, setAdmissible] = useState(seed.current.admissible)
  const classesQuery = useTravelClasses()
  const options = (classesQuery.data ?? []).filter((c) => c.journeyMode === seed.current.journeyMode && c.travelCategory === canonicalCategory(seed.current.travelCategory))
  const usesMaster = seed.current.journeyMode === 'AIR' || seed.current.journeyMode === 'RAIL'
  const [classCode, setClassCode] = useState(canonicalTravelClass(seed.current.journeyMode, seed.current.travelCategory, seed.current.classCode ?? seed.current.classLabel ?? ''))
  const [classLabel, setClassLabel] = useState(seed.current.classLabel ?? '')
  const selectedClass = options.find((c) => c.classCode === classCode) ??
    (classCode === canonicalTravelClass(seed.current.journeyMode, seed.current.travelCategory, seed.current.classCode ?? seed.current.classLabel ?? '')
      ? options.find((c) => c.classCode === canonicalTravelClass(seed.current.journeyMode, seed.current.travelCategory, seed.current.classLabel ?? '')) : undefined)
  const [fareLimit, setFareLimit] = useState(seed.current.fareLimit != null ? String(seed.current.fareLimit) : '')
  const [effectiveFrom, setEffectiveFrom] = useState(tomorrow())
  const [justification, setJustification] = useState('')
  const [errors, setErrors] = useState<string[]>([])

  const proposedFields = (): Record<string, unknown> =>
    seed.action === 'REVOKE' ? {} : { admissible, ...(usesMaster ? { class_code: admissible ? selectedClass?.classCode ?? null : null, class_label: admissible ? selectedClass?.classLabel ?? null : null } : { class_label: classLabel || null }), fare_limit: fareLimit ? Number(fareLimit) : null }

  const payload = (): TadaChangeRequestRequest => ({
    targetType: 'JOURNEY_ENTITLEMENT',
    action: seed.action,
    targetEntitlementId: seed.targetEntitlementId,
    proposedFields: proposedFields(),
    effectiveFrom,
    justification,
  })

  const create = useMutation({
    mutationFn: async () => (await apiClient.post<TadaChangeRequestResponse>(`${BASE}/requests`, payload())).data,
    onSuccess: (r) => {
      show({ tone: 'success', message: `Draft ${r.requestNumber} created. Submit it from the Change Requests tab when ready.` })
      qc.invalidateQueries({ queryKey: ['tada-requests'] })
      onClose()
    },
    onError: (e) => setErrors(describeApiErrorList(e, 'The change request could not be created.')),
  })

  const ready = justification.trim() !== '' && effectiveFrom !== '' && (seed.action === 'REVOKE' || !usesMaster || !admissible || Boolean(selectedClass))

  return (
    <Card className="mb-4 border-brand-forest/30">
      <div className="flex items-center justify-between">
        <h2 className="text-sm font-semibold text-slate-700">{seed.action} Journey Entitlement</h2>
        <SecondaryButton onClick={onClose}>Cancel</SecondaryButton>
      </div>
      {errors.length > 0 && <ul className="mt-2 list-inside list-disc text-xs text-red-600">{errors.map((e) => <li key={e}>{e}</li>)}</ul>}

      <div className="mt-3 grid gap-3 sm:grid-cols-2">
        {seed.action !== 'REVOKE' && (
          <>
            <label className="text-xs text-slate-600">Admissible
              <select className="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm" value={admissible ? 'yes' : 'no'} onChange={(e) => setAdmissible(e.target.value === 'yes')}>
                <option value="yes">Yes</option><option value="no">No</option>
              </select>
            </label>
            <label className="text-xs text-slate-600">Travel Class Label
              {usesMaster ? <select className="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm" value={selectedClass?.classCode ?? ''} disabled={classesQuery.isLoading || classesQuery.isError} onChange={(e) => setClassCode(e.target.value)}>
                <option value="">Select entitled class</option>
                {options.map((c) => <option key={c.id} value={c.classCode}>{c.classLabel}</option>)}
              </select> : <input className="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm" value={classLabel} onChange={(e) => setClassLabel(e.target.value)} />}
              {usesMaster && classesQuery.isError && <span className="text-red-600">Could not load travel classes. Reload before proposing a change.</span>}
            </label>
            <label className="text-xs text-slate-600">Fare Limit
              <input type="number" step="0.01" className="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm" value={fareLimit} onChange={(e) => setFareLimit(e.target.value)} />
            </label>
          </>
        )}
        <label className="text-xs text-slate-600">Effective From
          <input type="date" min={tomorrow()} className="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm" value={effectiveFrom} onChange={(e) => setEffectiveFrom(e.target.value)} />
        </label>
        <label className="text-xs text-slate-600 sm:col-span-2">Justification
          <textarea className="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm" value={justification} onChange={(e) => setJustification(e.target.value)} />
        </label>
      </div>

      <div className="mt-3">
        <PrimaryButton onClick={() => create.mutate()} disabled={!ready || create.isPending}>Save Draft</PrimaryButton>
      </div>
    </Card>
  )
}
