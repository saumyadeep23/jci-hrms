import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader } from '../../components/common/ui'
import type { MedicalRateCategory, MedicalRateLookupResponse } from '../../types/api'

const BASE = '/v1/medical/rate-masters'

const CATEGORIES: MedicalRateCategory[] = ['CONSULTATION', 'ACCOMMODATION', 'INVESTIGATION', 'PROCEDURE', 'PACKAGE', 'AYURVEDA', 'SPECTACLES']

function formatInr(amount: number | null): string {
  return amount != null ? `₹${amount.toFixed(2)}` : '-'
}

/**
 * MED-1's employee self-service eligibility lookup. Only ever shows ACTIVE, DB-driven rates - no
 * production rate value is hardcoded in this page. Reference eligibility only, never a sanction
 * decision - the page says so explicitly so nobody mistakes a lookup result for an approval.
 */
export function MedicalEligibilityLookupPage() {
  const [category, setCategory] = useState<MedicalRateCategory>('CONSULTATION')
  const [term, setTerm] = useState('')
  const [searchedTerm, setSearchedTerm] = useState('')

  const { data, isLoading, isError, refetch } = useQuery({
    queryKey: ['medical-rate-lookup', category, searchedTerm],
    queryFn: async () =>
      (await apiClient.get<MedicalRateLookupResponse[]>(`${BASE}/lookup`, {
        params: { category, term: searchedTerm || undefined },
      })).data,
  })

  return (
    <div>
      <PageHeader
        title="Check My Medical Eligibility"
        description="Search tests, procedures, packages, and other reimbursable items by category. Rates shown are the database's currently ACTIVE, effective-dated values for your grade/scale (or applicable to all grades) - never hardcoded. This is a reference lookup only, not a claim sanction decision."
      />

      <Card className="mb-4">
        <form className="grid gap-3 sm:grid-cols-3" onSubmit={(e) => { e.preventDefault(); setSearchedTerm(term) }}>
          <label className="text-xs font-medium text-slate-600">Category
            <select className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" value={category}
              onChange={(e) => setCategory(e.target.value as MedicalRateCategory)}>
              {CATEGORIES.map((c) => <option key={c} value={c}>{c}</option>)}
            </select>
          </label>
          <label className="text-xs font-medium text-slate-600 sm:col-span-2">Search term (test / procedure / package name)
            <input className="mt-1 block w-full rounded-md border border-slate-300 px-3 py-2 text-sm" value={term}
              onChange={(e) => setTerm(e.target.value)} placeholder="Leave blank for all applicable rates" />
            <span className="mt-1 block text-xs text-slate-500">Blank search shows every applicable rate in this category. Your grade is resolved from your HRMS record.</span>
          </label>
          <div className="sm:col-span-3">
            <button type="submit" className="rounded-md bg-brand-forest px-4 py-2 text-sm font-medium text-white hover:bg-brand-forest-dark">Search</button>
          </div>
        </form>
      </Card>

      {isLoading && <LoadingState label="Searching…" />}
      {isError && <ErrorState message="Could not load eligibility rates." retry={() => refetch()} />}
      {!isLoading && !isError && (data ?? []).length === 0 && (
        <EmptyState message="No active, effective-dated rate matches your search. This does not mean the item is not covered - it may mean the source rate has not yet been verified/approved, or you need a different search term." />
      )}

      <div className="space-y-3">
        {(data ?? []).map((row) => (
          <Card key={`${row.category}-${row.itemCode}-${row.gradeScaleCode}`}>
            <div className="flex flex-wrap items-start justify-between gap-2">
              <div>
                <h3 className="text-sm font-semibold text-slate-800">{row.itemName} <span className="text-xs text-slate-400">({row.itemCode})</span></h3>
                <p className="mt-1 text-sm text-slate-600">
                  Rate: <b>{formatInr(row.rateAmount)}</b> / {row.unit}
                  {row.recurrenceMonths != null && ` · recurrence: once per ${row.recurrenceMonths} month(s)`}
                </p>
                <p className="mt-1 text-xs text-slate-500">
                  Grade/scale: {row.gradeScaleCode} · Effective from {row.effectiveFrom}
                </p>
                {row.conditions && <p className="mt-1 text-xs text-slate-500">Conditions: {row.conditions}</p>}
                {row.providerConditions && <p className="mt-1 text-xs text-slate-500">Provider conditions: {row.providerConditions}</p>}
                <p className="mt-1 text-xs text-slate-400">Source: {row.sourceDocument}</p>
              </div>
              <Badge tone="success">Active</Badge>
            </div>
          </Card>
        ))}
      </div>

      <Card className="mt-4 bg-amber-50">
        <p className="text-xs text-amber-800">
          This lookup shows reference eligibility only. The actual amount allowed on a claim is decided
          during Bill Section scrutiny and Finance sanction, which may apply a reasoned override for
          good cause - it is never limited purely by this reference value.
        </p>
      </Card>
    </div>
  )
}
