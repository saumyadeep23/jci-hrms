import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { DateField } from '../common/DateField'
import { Badge } from '../common/ui'
import { ACCOUNTING_LABELS, EVIDENCE_LABELS, PAY_LABELS, PHASE_LABELS, humanise } from '../../lib/leavePolicy'
import type { LeavePolicyCategory, LeavePolicyField } from '../../types/api'

interface ChildRow { id: number; name: string; relationship: string; dateOfBirth: string | null }

const INPUT = 'w-full rounded-md border border-slate-300 px-3 py-2 text-sm'

/** Policy summary of the selected category: entitlement / usage / limits, pay and accounting consequence, documents, and the policy clause it comes from. */
export function LeavePolicyInfo({ category }: { category: LeavePolicyCategory }) {
  const accounting = category.code === 'COMMUTED' && category.accountingMode === 'BALANCE'
    ? 'Debited at twice the leave duration from your Half Pay Leave (HPL) balance'
    : ACCOUNTING_LABELS[category.accountingMode] ?? category.accountingMode
  const rows: [string, string | null][] = [
    ['Entitlement', category.entitlement],
    ['Your usage', category.usage],
    ['Limits', category.limits],
    ['Accounting', accounting],
    ['Pay', category.payConsequence ? PAY_LABELS[category.payConsequence] ?? category.payConsequence : null],
  ]
  return (
    <div className="rounded-md border border-slate-200 bg-slate-50 p-3 text-xs text-slate-600" data-testid="leave-policy-info">
      <dl className="grid gap-x-4 gap-y-1 sm:grid-cols-[8rem_1fr]">
        {rows.filter(([, v]) => v).map(([k, v]) => (
          <div key={k} className="contents">
            <dt className="font-medium text-slate-500">{k}</dt>
            <dd>{v}</dd>
          </div>
        ))}
        {category.documents.length > 0 && (
          <div className="contents">
            <dt className="font-medium text-slate-500">Documents</dt>
            <dd>
              <ul className="list-disc pl-4">
                {category.documents.map((d) => {
                  const [type, phase] = d.replace(')', '').split(' (')
                  return <li key={d}>{EVIDENCE_LABELS[type] ?? humanise(type)} <span className="text-slate-400">({PHASE_LABELS[phase?.toUpperCase()] ?? phase})</span></li>
                })}
              </ul>
            </dd>
          </div>
        )}
      </dl>
      <div className="mt-2 flex flex-wrap items-center gap-2">
        {!category.authorityConfirmed && <Badge tone="danger">Competent authority not yet defined - cannot be submitted</Badge>}
        {category.payrollIntegrationPending && <Badge tone="warning">Payroll integration pending</Badge>}
        {category.sourceClause && <span className="text-slate-400">{category.sourceClause}</span>}
      </div>
    </div>
  )
}

function ChildSelect({ employeeId, value, onChange, field }: { employeeId: number; value: string; onChange: (v: string) => void; field: LeavePolicyField }) {
  const family = useQuery({
    queryKey: ['leave-policy-children', employeeId],
    queryFn: async () => (await apiClient.get<{ dependents: ChildRow[] }>(`/employees/${employeeId}/family-nominees`)).data.dependents,
  })
  const children = (family.data ?? []).filter((d) => d.relationship === 'SON' || d.relationship === 'DAUGHTER')
  return (
    <select required={field.required} aria-label={field.label} value={value} onChange={(e) => onChange(e.target.value)} className={INPUT}>
      <option value="">{family.isLoading ? 'Loading family details...' : children.length ? 'Select child...' : 'No child recorded in your family details'}</option>
      {children.map((c) => (
        <option key={c.id} value={c.id}>{c.name}{c.dateOfBirth ? ` (born ${c.dateOfBirth})` : ''}</option>
      ))}
    </select>
  )
}

/** The category-specific fields of an application (delivery date, ground, purpose ...), rendered from the backend's field metadata. */
export function LeavePolicyFields({ fields, values, onChange, employeeId }: {
  fields: LeavePolicyField[]
  values: Record<string, unknown>
  onChange: (key: string, value: unknown) => void
  employeeId: number
}) {
  if (fields.length === 0) return null
  return (
    <div className="grid gap-3 sm:grid-cols-2" data-testid="leave-policy-fields">
      {fields.map((f) => {
        const label = <label className="mb-1 block text-xs font-medium text-slate-600">{f.label}{f.required && <span className="text-red-600"> *</span>}</label>
        const v = values[f.key]
        if (f.type === 'boolean') {
          return (
            <label key={f.key} className="flex items-start gap-2 text-sm text-slate-700 sm:col-span-2">
              <input type="checkbox" checked={v === true} onChange={(e) => onChange(f.key, e.target.checked)} className="mt-1" />
              <span>{f.label}{f.required && <span className="text-red-600"> *</span>}</span>
            </label>
          )
        }
        return (
          <div key={f.key} className={f.type === 'text' ? 'sm:col-span-2' : ''}>
            {f.type === 'date' ? (
              <DateField label={f.label + (f.required ? ' *' : '')} value={String(v ?? '')} onChange={(x) => onChange(f.key, x)} />
            ) : f.type === 'select' ? (
              <>
                {label}
                <select required={f.required} aria-label={f.label} value={String(v ?? '')} onChange={(e) => onChange(f.key, e.target.value)} className={INPUT}>
                  <option value="">Select...</option>
                  {f.options.map((o) => <option key={o} value={o}>{humanise(o)}</option>)}
                </select>
              </>
            ) : f.type === 'child' ? (
              <>{label}<ChildSelect employeeId={employeeId} field={f} value={String(v ?? '')} onChange={(x) => onChange(f.key, x)} /></>
            ) : (
              <>{label}<input aria-label={f.label} value={String(v ?? '')} onChange={(e) => onChange(f.key, e.target.value)} className={INPUT} /></>
            )}
          </div>
        )
      })}
    </div>
  )
}
