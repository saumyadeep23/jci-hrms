import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import { EVIDENCE_LABELS, buildCategoryDetails, friendlyReason, humanise, missingRequired, splitReason } from '../../lib/leavePolicy'
import { Badge, Card, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../common/ui'
import { LeavePolicyFields } from './LeavePolicyFields'
import type { LeaveApplicationResponse, LeaveConversionView, LeavePolicyCategory } from '../../types/api'

const NOT_A_TARGET = ['RH', 'LWP', 'COMMUTED']
const STATUS_TONE = { PENDING: 'warning', APPROVED: 'success', REJECTED: 'danger', CANCELLED: 'neutral' } as const

function messageOf(error: unknown, fallback: string) {
  const raw = describeApiError(error, fallback)
  const { code, text } = splitReason(raw)
  return friendlyReason(code, text || fallback)
}

/**
 * Leave Conversion request (Policy 14) - employee side: shown for a sanctioned leave. Convert into another kind within 30 calendar days of joining duty; the request
 * goes to the ORIGINAL sanctioning authority. The window and the target's admissibility are decided by the backend; this only collects the request.
 */
export function LeaveConversionPanel({ application, employeeId }: { application: LeaveApplicationResponse; employeeId: number }) {
  const queryClient = useQueryClient()
  const mine = useQuery({ queryKey: ['leave-conversions-mine'], queryFn: async () => (await apiClient.get<LeaveConversionView[]>('/leave-conversions/mine')).data })
  const categories = useQuery({ queryKey: ['leave-policy-eligibility'], queryFn: async () => (await apiClient.get<LeavePolicyCategory[]>('/leave-applications/policy/eligibility')).data })
  const [targetId, setTargetId] = useState('')
  const [reason, setReason] = useState('')
  const [values, setValues] = useState<Record<string, unknown>>({})
  const [files, setFiles] = useState<Record<string, File | null>>({})

  const existing = (mine.data ?? []).filter((c) => c.originalApplicationId === application.id)
  const live = existing.find((c) => c.status === 'PENDING' || c.status === 'APPROVED')
  const targets = (categories.data ?? []).filter((c) => c.applicable && c.leaveTypeId !== application.leaveTypeId && !NOT_A_TARGET.includes(c.code))
  const target = targets.find((c) => String(c.leaveTypeId) === targetId)
  const fields = target?.fields ?? []
  const evidenceTypes = (target?.documents ?? []).map((d) => d.split(' (')[0]).filter((t) => t !== 'FITNESS_CERTIFICATE' && t !== 'STUDY_REPORT')

  const request = useMutation({
    mutationFn: async () => {
      const evidenceDocuments: Record<string, number> = {}
      for (const type of evidenceTypes) {
        const file = files[type]
        if (!file) continue
        const form = new FormData()
        form.append('file', file)
        form.append('title', type)
        evidenceDocuments[type] = (await apiClient.post<{ documentId: number }>('/leave-conversions/evidence-upload', form, { headers: { 'Content-Type': 'multipart/form-data' } })).data.documentId
      }
      return (await apiClient.post('/leave-conversions', {
        originalApplicationId: application.id, targetLeaveTypeId: Number(targetId), reason, categoryDetails: buildCategoryDetails(fields, values), evidenceDocuments,
      })).data
    },
    onSuccess: () => { setReason(''); setTargetId(''); setValues({}); setFiles({}); queryClient.invalidateQueries({ queryKey: ['leave-conversions-mine'] }) },
  })
  const cancel = useMutation({
    mutationFn: async (id: number) => (await apiClient.post(`/leave-conversions/${id}/cancel`)).data,
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['leave-conversions-mine'] }),
  })

  if (application.status !== 'APPROVED' && existing.length === 0) return null
  return (
    <Card>
      <h3 className="mb-2 text-sm font-semibold text-slate-700">Convert this leave (policy 14)</h3>
      {mine.isLoading && <LoadingState />}
      {existing.map((c) => (
        <div key={c.id} className="mb-2 rounded border border-slate-100 p-2 text-xs" data-testid="conversion-row">
          <p className="flex flex-wrap items-center gap-2">
            <Badge tone={STATUS_TONE[c.status]}>{c.status}</Badge> to {c.targetLeaveTypeName} - decided by {c.assignedToName} (original sanctioning authority)
            {c.payrollAdjustmentPending && <Badge tone="warning">Payroll adjustment pending</Badge>}
          </p>
          {c.decisionRemarks && <p className="text-slate-500">&quot;{c.decisionRemarks}&quot;</p>}
          {c.status === 'PENDING' && <SecondaryButton onClick={() => cancel.mutate(c.id)} disabled={cancel.isPending}>Withdraw request</SecondaryButton>}
        </div>
      ))}
      {application.status === 'APPROVED' && !live && (
        <form className="space-y-3 text-sm" onSubmit={(e) => { e.preventDefault(); request.mutate() }}>
          <p className="text-xs text-slate-500">A leave taken earlier can be converted into leave of another kind on an application within 30 calendar days of joining duty after the leave; it is at the discretion of the original sanctioning authority and subject to leave-salary adjustment.</p>
          <label className="block text-xs font-medium text-slate-600">Convert to
            <select required value={targetId} onChange={(e) => { setTargetId(e.target.value); setValues({}) }} className="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm">
              <option value="">Select leave type...</option>
              {targets.map((c) => <option key={c.leaveTypeId} value={c.leaveTypeId}>{c.code} - {c.name}</option>)}
            </select>
          </label>
          {target && fields.length > 0 && <LeavePolicyFields fields={fields} values={values} employeeId={employeeId} onChange={(k, v) => setValues((prev) => ({ ...prev, [k]: v }))} />}
          {evidenceTypes.map((type) => (
            <label key={type} className="block text-xs font-medium text-slate-600">{EVIDENCE_LABELS[type] ?? humanise(type)}
              <input type="file" onChange={(e) => setFiles({ ...files, [type]: e.target.files?.[0] ?? null })} className="mt-1 block w-full rounded border border-slate-300 px-2 py-1 text-xs" />
            </label>
          ))}
          <label className="block text-xs font-medium text-slate-600">Reason
            <textarea required value={reason} onChange={(e) => setReason(e.target.value)} rows={2} className="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
          </label>
          <PrimaryButton type="submit" disabled={!targetId || !reason.trim() || missingRequired(fields, values).length > 0 || request.isPending}>Request conversion</PrimaryButton>
          {request.isError && <ErrorState message={messageOf(request.error, 'The conversion request was not accepted.')} />}
        </form>
      )}
    </Card>
  )
}

/** Conversion requests waiting for the ORIGINAL sanctioning authority (the signed-in officer). */
export function LeaveConversionInbox() {
  const queryClient = useQueryClient()
  const [remarks, setRemarks] = useState<Record<number, string>>({})
  const inbox = useQuery({ queryKey: ['leave-conversions-awaiting'], queryFn: async () => (await apiClient.get<LeaveConversionView[]>('/leave-conversions/awaiting-my-decision')).data, retry: false })
  const decide = useMutation({
    mutationFn: async ({ id, approve }: { id: number; approve: boolean }) =>
      (await apiClient.post(`/leave-conversions/${id}/${approve ? 'approve' : 'reject'}`, { remarks: (remarks[id] ?? '').trim() || null })).data,
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['leave-conversions-awaiting'] }),
  })
  if (inbox.isError || (inbox.data && inbox.data.length === 0)) return null
  return (
    <Card>
      <h2 className="mb-2 text-sm font-semibold text-slate-700">Leave conversion requests (you are the original sanctioning authority)</h2>
      {inbox.isLoading && <LoadingState />}
      <ul className="divide-y divide-slate-100 text-xs">
        {(inbox.data ?? []).map((c) => (
          <li key={c.id} className="space-y-1 py-2" data-testid="conversion-inbox-row">
            <p className="font-medium text-slate-700">{c.employeeCode} · {c.employeeName}: {c.originalLeaveType} → {c.targetLeaveTypeName}</p>
            <p className="text-slate-500">{formatDate(c.startDate)} to {formatDate(c.endDate)} · joined duty {formatDate(c.returnDate)} · request by {formatDate(c.deadline)}</p>
            <p className="text-slate-600">&quot;{c.reason}&quot;</p>
            <div className="flex flex-wrap items-center gap-2">
              <input aria-label="Decision remarks" value={remarks[c.id] ?? ''} onChange={(e) => setRemarks({ ...remarks, [c.id]: e.target.value })} placeholder="Remarks" className="rounded border border-slate-300 px-2 py-1" />
              <PrimaryButton onClick={() => decide.mutate({ id: c.id, approve: true })} disabled={decide.isPending}>Approve conversion</PrimaryButton>
              <SecondaryButton onClick={() => decide.mutate({ id: c.id, approve: false })} disabled={decide.isPending || !(remarks[c.id] ?? '').trim()}>Reject</SecondaryButton>
            </div>
          </li>
        ))}
      </ul>
      {decide.isError && <ErrorState message={messageOf(decide.error, 'The decision could not be recorded.')} />}
    </Card>
  )
}
