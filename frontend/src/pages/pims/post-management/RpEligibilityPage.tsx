import { useState } from 'react'
import { apiClient } from '../../../api/client'
import type {
  GroupVacancyDiagnosticResponse,
  EmployeeEligibilityResponse,
  CandidateEligibilityEntry,
  EligibilityReasonCode,
} from '../../../types/api'

interface PageResponse<T> {
  content: T[]
  totalElements: number
  totalPages: number
}

type ActiveTab = 'vacancy' | 'employee' | 'candidates'

const REASON_LABEL: Record<EligibilityReasonCode, string> = {
  NO_APPROVED_RULE: 'No approved rule',
  RULE_WRONG_SCOPE: 'Rule scope mismatch',
  FEEDER_SCALE_NOT_IN_RULE: 'Feeder scale not covered by rule',
  TARGET_SCALE_NOT_PERMITTED: 'Target scale not permitted',
  CROSS_CADRE_PATH: 'Cross-cadre path',
  NO_TARGET_CAPACITY: 'No target-group vacancy',
  MISSING_POST_FACTS: 'No active substantive post found',
  AMBIGUOUS_POST_FACTS: 'Multiple active substantive posts',
  INCOMPLETE_EMPLOYEE_DATA: 'Grade/scale data missing on post',
  ELIGIBLE: 'Eligible',
}

function ReadOnlyNotice() {
  return (
    <div className="mb-4 flex items-start gap-2 rounded border border-amber-300 bg-amber-50 px-4 py-3 text-sm text-amber-800">
      <span className="mt-0.5">⚠</span>
      <span>
        <strong>Read-only diagnostic.</strong> This tool never creates a promotion, modifies
        incumbency, changes payroll, updates seniority, or reserves a vacancy. DPC committee,
        meeting, and sealed-cover processing are out of scope.
      </span>
    </div>
  )
}

function ReasonBadges({ reasons }: { reasons: EligibilityReasonCode[] }) {
  return (
    <div className="flex flex-wrap gap-1">
      {reasons.map((r) => (
        <span
          key={r}
          className={`rounded px-2 py-0.5 text-xs font-medium ${
            r === 'ELIGIBLE'
              ? 'bg-green-100 text-green-800'
              : 'bg-red-100 text-red-700'
          }`}
        >
          {REASON_LABEL[r] ?? r}
        </span>
      ))}
    </div>
  )
}

// ─── Vacancy Diagnostic tab ───────────────────────────────────────────────────

function VacancyTab() {
  const [groupId, setGroupId] = useState('')
  const [asOf, setAsOf] = useState('')
  const [result, setResult] = useState<GroupVacancyDiagnosticResponse | null>(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const run = () => {
    if (!groupId.trim()) return
    setLoading(true)
    setError(null)
    setResult(null)
    const params = new URLSearchParams({ groupId })
    if (asOf) params.set('asOf', asOf)
    apiClient
      .get<GroupVacancyDiagnosticResponse>(`/api/v1/post-management/rp-eligibility/vacancy?${params}`)
      .then((r) => setResult(r.data))
      .catch((e: unknown) => setError(String((e as { message?: string }).message ?? e)))
      .finally(() => setLoading(false))
  }

  return (
    <div>
      <ReadOnlyNotice />
      <div className="mb-4 flex flex-wrap items-end gap-3">
        <div>
          <label className="mb-1 block text-sm font-medium text-slate-700">Group ID</label>
          <input
            type="number"
            value={groupId}
            onChange={(e) => setGroupId(e.target.value)}
            placeholder="e.g. 12"
            className="rounded border border-slate-300 px-3 py-1.5 text-sm"
          />
        </div>
        <div>
          <label className="mb-1 block text-sm font-medium text-slate-700">As-of date (optional)</label>
          <input
            type="date"
            value={asOf}
            onChange={(e) => setAsOf(e.target.value)}
            className="rounded border border-slate-300 px-3 py-1.5 text-sm"
          />
        </div>
        <button
          onClick={run}
          disabled={loading || !groupId.trim()}
          className="rounded bg-brand-forest px-4 py-1.5 text-sm font-medium text-white disabled:opacity-50"
        >
          {loading ? 'Loading…' : 'Check Vacancy'}
        </button>
      </div>

      {error && <p className="mb-4 text-sm text-red-600">{error}</p>}

      {result && (
        <div className="rounded border border-slate-200 bg-white p-4">
          <h3 className="mb-3 text-base font-semibold text-slate-800">
            {result.groupCode} — {result.groupTitle}
          </h3>
          <dl className="mb-4 grid grid-cols-2 gap-x-6 gap-y-2 text-sm sm:grid-cols-4">
            <div>
              <dt className="text-slate-500">As-of</dt>
              <dd className="font-medium">{result.asOf}</dd>
            </div>
            <div>
              <dt className="text-slate-500">Cadre</dt>
              <dd className="font-medium">{result.cadre}</dd>
            </div>
            <div>
              <dt className="text-slate-500">Sanctioned</dt>
              <dd className="font-medium text-slate-800">{result.sanctionedCount}</dd>
            </div>
            <div>
              <dt className="text-slate-500">Occupied</dt>
              <dd className="font-medium text-slate-800">{result.occupiedCount}</dd>
            </div>
            <div>
              <dt className="text-slate-500">Active posts</dt>
              <dd className="font-medium">{result.activePostCount}</dd>
            </div>
            <div>
              <dt className="text-slate-500">Vacant seats</dt>
              <dd className={`font-semibold ${result.vacantCount > 0 ? 'text-green-700' : 'text-red-600'}`}>
                {result.vacantCount}
              </dd>
            </div>
          </dl>

          {result.byScale.length > 0 && (
            <div>
              <h4 className="mb-2 text-sm font-semibold text-slate-700">By grade scale</h4>
              <table className="w-full text-sm">
                <thead>
                  <tr className="border-b border-slate-100 text-left text-xs text-slate-500">
                    <th className="pb-1 pr-4">Scale</th>
                    <th className="pb-1 pr-4">Active posts</th>
                    <th className="pb-1 pr-4">Occupied</th>
                    <th className="pb-1">Vacant</th>
                  </tr>
                </thead>
                <tbody>
                  {result.byScale.map((s) => (
                    <tr key={s.scaleId} className="border-b border-slate-50">
                      <td className="py-1 pr-4 font-medium">{s.scaleCode}</td>
                      <td className="py-1 pr-4">{s.activePostCount}</td>
                      <td className="py-1 pr-4">{s.occupiedCount}</td>
                      <td className={`py-1 font-medium ${s.vacantCount > 0 ? 'text-green-700' : 'text-slate-400'}`}>
                        {s.vacantCount}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}
    </div>
  )
}

// ─── Employee Preview tab ─────────────────────────────────────────────────────

function EmployeePreviewTab() {
  const [employeeId, setEmployeeId] = useState('')
  const [targetGroupId, setTargetGroupId] = useState('')
  const [asOf, setAsOf] = useState('')
  const [result, setResult] = useState<EmployeeEligibilityResponse | null>(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const run = () => {
    if (!employeeId.trim() || !targetGroupId.trim()) return
    setLoading(true)
    setError(null)
    setResult(null)
    const params = new URLSearchParams({ employeeId, targetGroupId })
    if (asOf) params.set('asOf', asOf)
    apiClient
      .get<EmployeeEligibilityResponse>(`/api/v1/post-management/rp-eligibility/employee-preview?${params}`)
      .then((r) => setResult(r.data))
      .catch((e: unknown) => setError(String((e as { message?: string }).message ?? e)))
      .finally(() => setLoading(false))
  }

  return (
    <div>
      <ReadOnlyNotice />
      <div className="mb-4 flex flex-wrap items-end gap-3">
        <div>
          <label className="mb-1 block text-sm font-medium text-slate-700">Employee ID</label>
          <input
            type="number"
            value={employeeId}
            onChange={(e) => setEmployeeId(e.target.value)}
            placeholder="e.g. 42"
            className="rounded border border-slate-300 px-3 py-1.5 text-sm"
          />
        </div>
        <div>
          <label className="mb-1 block text-sm font-medium text-slate-700">Target Group ID</label>
          <input
            type="number"
            value={targetGroupId}
            onChange={(e) => setTargetGroupId(e.target.value)}
            placeholder="e.g. 7"
            className="rounded border border-slate-300 px-3 py-1.5 text-sm"
          />
        </div>
        <div>
          <label className="mb-1 block text-sm font-medium text-slate-700">As-of date (optional)</label>
          <input
            type="date"
            value={asOf}
            onChange={(e) => setAsOf(e.target.value)}
            className="rounded border border-slate-300 px-3 py-1.5 text-sm"
          />
        </div>
        <button
          onClick={run}
          disabled={loading || !employeeId.trim() || !targetGroupId.trim()}
          className="rounded bg-brand-forest px-4 py-1.5 text-sm font-medium text-white disabled:opacity-50"
        >
          {loading ? 'Loading…' : 'Check Eligibility'}
        </button>
      </div>

      {error && <p className="mb-4 text-sm text-red-600">{error}</p>}

      {result && (
        <div className={`rounded border p-4 ${result.eligible ? 'border-green-200 bg-green-50' : 'border-red-200 bg-red-50'}`}>
          <div className="mb-3 flex items-center gap-2">
            <span className={`rounded-full px-3 py-1 text-sm font-semibold ${result.eligible ? 'bg-green-600 text-white' : 'bg-red-600 text-white'}`}>
              {result.eligible ? 'ELIGIBLE' : 'NOT ELIGIBLE'}
            </span>
            <span className="text-sm text-slate-600">
              Employee {result.employeeCode} · As-of {result.asOf}
            </span>
          </div>

          <ReasonBadges reasons={result.reasons} />

          <dl className="mt-3 grid grid-cols-2 gap-x-6 gap-y-2 text-sm sm:grid-cols-3">
            {result.feederGroupCode && (
              <div>
                <dt className="text-slate-500">Feeder group</dt>
                <dd className="font-medium">{result.feederGroupCode}</dd>
              </div>
            )}
            {result.feederScaleCode && (
              <div>
                <dt className="text-slate-500">Feeder scale</dt>
                <dd className="font-medium">{result.feederScaleCode}</dd>
              </div>
            )}
            {result.targetGroupCode && (
              <div>
                <dt className="text-slate-500">Target group</dt>
                <dd className="font-medium">{result.targetGroupCode}</dd>
              </div>
            )}
            {result.matchedRuleSetCode && (
              <div>
                <dt className="text-slate-500">Rule set</dt>
                <dd className="font-medium">{result.matchedRuleSetCode}</dd>
              </div>
            )}
          </dl>
        </div>
      )}
    </div>
  )
}

// ─── Eligible Candidates tab ──────────────────────────────────────────────────

function EligibleCandidatesTab() {
  const [ruleSetId, setRuleSetId] = useState('')
  const [asOf, setAsOf] = useState('')
  const [page, setPage] = useState(0)
  const [result, setResult] = useState<PageResponse<CandidateEligibilityEntry> | null>(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const run = (p = 0) => {
    if (!ruleSetId.trim()) return
    setLoading(true)
    setError(null)
    const params = new URLSearchParams({ ruleSetId, page: String(p), size: '20' })
    if (asOf) params.set('asOf', asOf)
    apiClient
      .get<PageResponse<CandidateEligibilityEntry>>(`/api/v1/post-management/rp-eligibility/candidates?${params}`)
      .then((r) => { setResult(r.data); setPage(p) })
      .catch((e: unknown) => setError(String((e as { message?: string }).message ?? e)))
      .finally(() => setLoading(false))
  }

  return (
    <div>
      <ReadOnlyNotice />
      <div className="mb-4 flex flex-wrap items-end gap-3">
        <div>
          <label className="mb-1 block text-sm font-medium text-slate-700">Rule Set ID</label>
          <input
            type="number"
            value={ruleSetId}
            onChange={(e) => setRuleSetId(e.target.value)}
            placeholder="e.g. 3"
            className="rounded border border-slate-300 px-3 py-1.5 text-sm"
          />
        </div>
        <div>
          <label className="mb-1 block text-sm font-medium text-slate-700">As-of date (optional)</label>
          <input
            type="date"
            value={asOf}
            onChange={(e) => setAsOf(e.target.value)}
            className="rounded border border-slate-300 px-3 py-1.5 text-sm"
          />
        </div>
        <button
          onClick={() => run(0)}
          disabled={loading || !ruleSetId.trim()}
          className="rounded bg-brand-forest px-4 py-1.5 text-sm font-medium text-white disabled:opacity-50"
        >
          {loading ? 'Loading…' : 'List Candidates'}
        </button>
      </div>

      {error && <p className="mb-4 text-sm text-red-600">{error}</p>}

      {result && (
        <div>
          <p className="mb-2 text-sm text-slate-600">
            {result.totalElements} feeder-group incumbent{result.totalElements !== 1 ? 's' : ''} found
          </p>
          <table className="w-full text-sm">
            <thead>
              <tr className="border-b border-slate-200 text-left text-xs text-slate-500">
                <th className="pb-2 pr-4">Code</th>
                <th className="pb-2 pr-4">Name</th>
                <th className="pb-2 pr-4">Status</th>
                <th className="pb-2">Reason(s)</th>
              </tr>
            </thead>
            <tbody>
              {result.content.map((c) => (
                <tr key={c.employeeId} className="border-b border-slate-50">
                  <td className="py-2 pr-4 font-medium">{c.employeeCode}</td>
                  <td className="py-2 pr-4">{c.employeeName}</td>
                  <td className="py-2 pr-4">
                    <span className={`rounded px-2 py-0.5 text-xs font-semibold ${c.eligible ? 'bg-green-100 text-green-800' : 'bg-red-100 text-red-700'}`}>
                      {c.eligible ? 'Eligible' : 'Not eligible'}
                    </span>
                  </td>
                  <td className="py-2">
                    <ReasonBadges reasons={c.reasons} />
                  </td>
                </tr>
              ))}
              {result.content.length === 0 && (
                <tr>
                  <td colSpan={4} className="py-4 text-center text-slate-400">
                    No incumbents in feeder group as-of this date.
                  </td>
                </tr>
              )}
            </tbody>
          </table>

          {result.totalPages > 1 && (
            <div className="mt-3 flex gap-2">
              <button
                disabled={page === 0}
                onClick={() => run(page - 1)}
                className="rounded border border-slate-300 px-3 py-1 text-sm disabled:opacity-40"
              >
                Previous
              </button>
              <span className="px-3 py-1 text-sm text-slate-600">
                Page {page + 1} of {result.totalPages}
              </span>
              <button
                disabled={page >= result.totalPages - 1}
                onClick={() => run(page + 1)}
                className="rounded border border-slate-300 px-3 py-1 text-sm disabled:opacity-40"
              >
                Next
              </button>
            </div>
          )}
        </div>
      )}
    </div>
  )
}

// ─── Page ─────────────────────────────────────────────────────────────────────

export function RpEligibilityPage() {
  const [activeTab, setActiveTab] = useState<ActiveTab>('vacancy')

  const TABS: { id: ActiveTab; label: string }[] = [
    { id: 'vacancy', label: 'Vacancy Diagnostic' },
    { id: 'employee', label: 'Employee Preview' },
    { id: 'candidates', label: 'Eligible Candidates' },
  ]

  return (
    <div>
      <h2 className="mb-1 text-lg font-semibold text-slate-800">R&P Eligibility &amp; Vacancy</h2>
      <p className="mb-4 text-sm text-slate-500">
        Diagnostic tools for vacancy and promotion eligibility under approved R&amp;P rules.
        No promotions are created or reserved.
      </p>

      <div className="mb-6 flex gap-1 border-b border-slate-200">
        {TABS.map((t) => (
          <button
            key={t.id}
            onClick={() => setActiveTab(t.id)}
            className={`rounded-t px-4 py-2 text-sm font-medium transition-colors ${
              activeTab === t.id
                ? 'border-b-2 border-brand-forest text-brand-forest'
                : 'text-slate-500 hover:text-slate-700'
            }`}
          >
            {t.label}
          </button>
        ))}
      </div>

      {activeTab === 'vacancy' && <VacancyTab />}
      {activeTab === 'employee' && <EmployeePreviewTab />}
      {activeTab === 'candidates' && <EligibleCandidatesTab />}
    </div>
  )
}
