import { apiClient } from '../../api/client'
import { formatEmployee, formatPostFull } from '../../lib/postManagementLabels'
import type { Page, PostLookupPurpose, PostLookupResult } from '../../types/api'
import { SearchableCombobox } from '../common/SearchableCombobox'
import { Badge } from '../common/ui'

const STATUS_TONE = {
  VACANT: 'warning',
  OCCUPIED: 'success',
  FROZEN: 'neutral',
  ABOLISHED: 'danger',
  APPROVED_PENDING: 'brand',
} as const

const ELIGIBILITY_HINT: Record<PostLookupPurpose, string> = {
  MOVEMENT_DESTINATION_SUBSTANTIVE: 'Only eligible vacant seats are listed.',
  MOVEMENT_DESTINATION_NON_SUBSTANTIVE: 'Vacant and occupied seats are listed; frozen, abolished and approved-pending seats are not.',
  MOVEMENT_SOURCE: 'Abolished seats are not listed.',
  RECON_HOLD: 'Abolished seats are not listed.',
  ROSTER_MAPPING: 'Abolished and frozen seats are not listed.',
  AUTHORITY_CONFIGURATION: 'Only occupied posts are listed. An authority cannot be assigned to a vacant post.',
  AUTHORITY_HISTORY: 'All seats, including abolished ones, are listed.',
  IDENTITY_CHANGE: 'Abolished seats are not listed.',
  HISTORY_ROSTER: 'All seats, including abolished ones, are listed.',
  HISTORY_POSTING: 'All seats, including abolished ones, are listed.',
  HIERARCHY_LINK: 'Abolished seats are not listed.',
}

/**
 * Searchable Post Master selector: title first, then business post code, department / designation and status -
 * "Manager (IT) — HO-IT-E3-004 — IT / E3 — VACANT". Search covers post number, business code, legacy code,
 * title, department, designation and the current incumbent's employee code or name. The {@code purpose} makes
 * the server return only seats eligible for that workflow. The workflow reads the internal id from the selected
 * record ({@code value.id}); the user never sees or types it.
 */
export function PostBusinessSelector({
  value,
  onChange,
  purpose,
  label = 'Post',
  required,
  disabled,
  incumbentEmployeeId,
  showEligibilityHint = true,
  helpText,
  debounceMs,
}: {
  value: PostLookupResult | null
  onChange: (post: PostLookupResult | null) => void
  purpose: PostLookupPurpose
  label?: string
  required?: boolean
  disabled?: boolean
  /** MOVEMENT_SOURCE: restrict to seats this employee holds substantively (internal id of an already-selected employee). */
  incumbentEmployeeId?: number | null
  showEligibilityHint?: boolean
  /** Replaces the default eligibility hint. */
  helpText?: string
  debounceMs?: number
}) {
  return (
    <SearchableCombobox<PostLookupResult>
      label={label}
      required={required}
      disabled={disabled}
      value={value}
      onChange={onChange}
      queryKey={['pm-lookup-posts', purpose, incumbentEmployeeId ?? null]}
      fetchPage={async (q) => {
        const { data } = await apiClient.get<Page<PostLookupResult>>('/v1/post-management/lookups/posts', {
          params: { q, purpose, incumbentEmployeeId: incumbentEmployeeId ?? undefined, page: 0, size: 15 },
        })
        return { items: data.content, hasMore: !data.last }
      }}
      getKey={(p) => p.id}
      formatSelected={(p) => formatPostFull(p)}
      isExactMatch={(p, q) => {
        const needle = q.toLowerCase()
        return [p.businessPostCode, p.postNumber, p.legacyPostCode].some((code) => code?.toLowerCase() === needle)
      }}
      emptyMessage={(q) => `No eligible post found for "${q}". Check the business post code, post number or title and try again.`}
      placeholder="Search by title, business post code, post number, legacy code, department or incumbent"
      helpText={helpText ?? (showEligibilityHint ? ELIGIBILITY_HINT[purpose] : undefined)}
      minChars={0}
      debounceMs={debounceMs}
      renderOption={(p) => (
        <>
          <div className="flex flex-wrap items-center gap-x-1.5 text-sm">
            <span className="font-semibold text-slate-800">{p.title}</span>
            <span className="text-slate-400">—</span>
            <span className="font-mono text-xs text-slate-700">{p.businessPostCode ?? p.postNumber ?? '—'}</span>
            <span className="text-slate-400">—</span>
            <span className="text-xs text-slate-500">{p.departmentName} / {p.designationTitle}</span>
            <span className="text-slate-400">—</span>
            <Badge tone={STATUS_TONE[p.vacancyStatus] ?? 'neutral'} className="!px-2 !py-0.5">{p.vacancyStatus}</Badge>
          </div>
          {(p.postNumber || p.legacyPostCode || p.incumbent) && (
            <div className="text-xs text-slate-500">
              {p.postNumber && <>Post No. {p.postNumber}</>}
              {p.legacyPostCode && <>{p.postNumber ? ' · ' : ''}Legacy {p.legacyPostCode}</>}
              {p.incumbent && (
                <>
                  {p.postNumber || p.legacyPostCode ? ' · ' : ''}Incumbent: {formatEmployee(p.incumbent.employeeCode, p.incumbent.employeeName)}
                </>
              )}
            </div>
          )}
        </>
      )}
    />
  )
}
