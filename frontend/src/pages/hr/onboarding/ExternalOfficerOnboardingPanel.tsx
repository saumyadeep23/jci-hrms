import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link } from 'react-router-dom'
import { apiClient } from '../../../api/client'
import { describeApiError } from '../../../lib/apiError'
import { formatDate } from '../../../lib/date'
import { Card, ErrorState, LoadingState, PageHeader, PrimaryButton } from '../../../components/common/ui'
import { DocumentUploadField } from './DocumentUploadField'
import type { DepartmentResponse, DesignationResponse, EmployeeResponse, FunctionalRoleMasterResponse, GradeScaleMasterResponse, Page, RegionalOfficeResponse, PostLookupResult } from '../../../types/api'

interface Officer {
  employeeId: number; employeeCode: string; employeeName: string; parentOrganisation: string; parentDesignation: string
  officialEmail: string; orderReference: string; chargeFrom: string; chargeTo: string | null
  reimbursementUntil: string | null; tadaScaleCode: string; activeCharge: boolean; chargeClosed?: boolean
}
interface ReportingMapping {
  id: number; employeeId: number; purpose: string; authorityType: string; postId: number | null; roleId: string | null
  departmentId: number | null; officeId: number | null; validFrom: string; validTo: string | null; orderReference: string
}

const EMPTY = {
  salutation: 'MR', firstName: '', lastName: '', gender: '', maritalStatus: '', dateOfBirth: '', panNumber: '', officialEmail: '', phone: '',
  parentOrganisation: '', parentDesignation: '', departmentId: '', designationId: '', officeId: '', orderReference: '', orderDate: '', orderDocument: '',
  chargeFrom: '', chargeTo: '', parentEmailVerified: false, tadaScaleCode: '', authorityType: 'FUNCTIONAL_ROLE', postId: '', functionalRoleId: '',
  bankName: '', bankBranch: '', bankAccountNumber: '', bankIfsc: '', bankDocument: '', bankVerified: false,
}
type Form = typeof EMPTY
const inputClass = 'w-full rounded-md border border-slate-300 px-3 py-2 text-sm'

export function ExternalOfficerOnboardingPanel() {
  const [tab, setTab] = useState<'create' | 'records' | 'reporting'>('create')
  const [form, setForm] = useState<Form>(EMPTY)
  const [created, setCreated] = useState<Officer | null>(null)
  const [closing, setClosing] = useState<Officer | null>(null)
  const [endDate, setEndDate] = useState('')
  const [reimbursementUntil, setReimbursementUntil] = useState('')
  const [renewing, setRenewing] = useState<Officer | null>(null)
  const [renewal, setRenewal] = useState({ chargeFrom: '', chargeTo: '', orderReference: '', orderDate: '', orderDocument: '', tadaScaleCode: '', postId: '', functionalRoleId: '', authorityType: 'FUNCTIONAL_ROLE' })
  const client = useQueryClient()
  const departments = useQuery({ queryKey: ['external-departments'], queryFn: async () => (await apiClient.get<Page<DepartmentResponse>>('/departments', { params: { size: 500 } })).data.content })
  const designations = useQuery({ queryKey: ['external-designations'], queryFn: async () => (await apiClient.get<Page<DesignationResponse>>('/designations', { params: { size: 500 } })).data.content })
  const offices = useQuery({ queryKey: ['external-offices'], queryFn: async () => (await apiClient.get<Page<RegionalOfficeResponse>>('/v1/offices', { params: { size: 500 } })).data.content })
  const scales = useQuery({ queryKey: ['external-scales'], queryFn: async () => (await apiClient.get<GradeScaleMasterResponse[]>('/v1/masters/grade-scales')).data })
  const roles = useQuery({ queryKey: ['functional-roles'], queryFn: async () => (await apiClient.get<FunctionalRoleMasterResponse[]>('/v1/master/functional-roles')).data })
  const posts = useQuery({ queryKey: ['external-posts'], queryFn: async () => (await apiClient.get<Page<PostLookupResult>>('/v1/post-management/lookups/posts', { params: { size: 500 } })).data.content })
  const officers = useQuery({ queryKey: ['external-officers'], queryFn: async () => (await apiClient.get<Officer[]>('/onboarding/external-officers')).data })
  const lookupsFailed = [departments, designations, offices, scales, roles, posts].some(query => query.isError)
  const create = useMutation({ mutationFn: async () => (await apiClient.post<Officer>('/onboarding/external-officers', {
    ...form, departmentId: Number(form.departmentId), designationId: Number(form.designationId), officeId: Number(form.officeId),
    chargeTo: form.chargeTo || null, postId: form.authorityType === 'POST' ? Number(form.postId) : null,
    functionalRoleId: form.authorityType === 'FUNCTIONAL_ROLE' ? form.functionalRoleId : null,
  })).data, onSuccess: (officer) => { setCreated(officer); setForm(EMPTY); client.invalidateQueries({ queryKey: ['external-officers'] }); client.invalidateQueries({ queryKey: ['employee-onboarding-directory'] }) } })
  const close = useMutation({ mutationFn: async () => apiClient.post(`/onboarding/external-officers/${closing?.employeeId}/close`, { endDate, reimbursementUntil: reimbursementUntil || null }),
    onSuccess: () => { setClosing(null); client.invalidateQueries({ queryKey: ['external-officers'] }) } })
  function field<K extends keyof Form>(key: K, value: Form[K]) { setForm(previous => ({ ...previous, [key]: value })) }
  const renew = useMutation({ mutationFn: async () => apiClient.post(`/onboarding/external-officers/${renewing?.employeeId}/renew`, { ...renewal, chargeTo: renewal.chargeTo || null, postId: renewal.authorityType === 'POST' ? Number(renewal.postId) : null, functionalRoleId: renewal.authorityType === 'FUNCTIONAL_ROLE' ? renewal.functionalRoleId : null }), onSuccess: () => { setRenewing(null); client.invalidateQueries({ queryKey: ['external-officers'] }) } })
  function input(key: keyof Form, label: string, type = 'text', required = true) {
    return <label className="block text-sm" key={key}>{label}{required ? ' *' : ''}<input className={inputClass} type={type} required={required} value={String(form[key])} onChange={event => field(key, event.target.value as never)} /></label>
  }
  function select(key: keyof Form, label: string, options: Array<{ id: string | number; label: string }>) {
    return <label className="block text-sm" key={key}>{label} *<select required className={inputClass} value={String(form[key])} onChange={event => field(key, event.target.value as never)}><option value="">Select…</option>{options.map(option => <option key={option.id} value={option.id}>{option.label}</option>)}</select></label>
  }
  const assignableRoles = (roles.data ?? []).filter(role => role.active && !role.managedThroughPostAuthority)
  return <div>
    <PageHeader title="External Officer — Additional Charge" description="Create an individual personnel record for approvals, tours and TA/DA reimbursement." />
    <div className="mb-4 flex flex-wrap gap-2">{(['create', 'records', 'reporting'] as const).map(value => <button key={value} type="button" onClick={() => setTab(value)} className={`rounded-full px-4 py-2 text-sm ${tab === value ? 'bg-brand-forest text-white' : 'bg-slate-100'}`}>{value === 'create' ? 'Onboard External Officer' : value === 'records' ? 'Charge Register' : 'Reporting Authority'}</button>)}</div>
    {created && <Card className="mb-4 bg-emerald-50"><p>Created {created.employeeCode} — {created.employeeName}. Charge assignment and reimbursement bank details have been recorded.</p><Link className="font-medium text-brand-forest underline" to="/admin/users">Continue to User Onboarding to send the login invitation and assign access</Link></Card>}
    {tab === 'create' && <Card>
      <p className="mb-4 text-sm text-slate-600">Salary, CPF, increments, leave accrual, attendance and biometric registration do not apply. TA/DA entitlement is configured separately from salary.</p>
      {lookupsFailed && <ErrorState message="Some onboarding options could not be loaded. Refresh before continuing." />}
      <form onSubmit={event => { event.preventDefault(); create.mutate() }}>
        <div className="grid gap-4 md:grid-cols-2">
          {select('salutation', 'Salutation', [{ id: 'MR', label: 'Mr' }, { id: 'MS', label: 'Ms' }, { id: 'MRS', label: 'Mrs' }, { id: 'DR', label: 'Dr' }])}
          {input('firstName', 'First name')}{input('lastName', 'Last name', 'text', false)}
          {select('gender', 'Gender', [{ id: 'MALE', label: 'Male' }, { id: 'FEMALE', label: 'Female' }, { id: 'OTHER', label: 'Other' }])}
          {select('maritalStatus', 'Marital status', [{ id: 'SINGLE', label: 'Single' }, { id: 'MARRIED', label: 'Married' }, { id: 'DIVORCED', label: 'Divorced' }, { id: 'WIDOWED', label: 'Widowed' }])}
          {input('dateOfBirth', 'Date of birth', 'date')}{input('panNumber', 'PAN')}{input('phone', 'Contact number', 'tel')}
          {input('parentOrganisation', 'Parent organisation')}{input('parentDesignation', 'Substantive designation in parent organisation')}
          {input('officialEmail', 'Login email — JCI or parent organisation official email', 'email')}
          <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={form.parentEmailVerified} onChange={event => field('parentEmailVerified', event.target.checked)} />I have verified this parent-organisation official email against the appointment records (required for non-JCI email).</label>
          {select('departmentId', 'JCI department', (departments.data ?? []).map(d => ({ id: d.id, label: d.name })))}
          {select('designationId', 'JCI designation for display', (designations.data ?? []).map(d => ({ id: d.id, label: d.title })))}
          {select('officeId', 'JCI office for this charge', (offices.data ?? []).map(d => ({ id: d.id, label: d.name })))}
          {input('orderReference', 'Charge appointment order reference')}{input('orderDate', 'Appointment order date', 'date')}{input('chargeFrom', 'Charge commencement', 'date')}{input('chargeTo', 'Charge end (if specified)', 'date', false)}
          <DocumentUploadField label="Charge appointment order *" category="APPOINTMENT_ORDER" maxSizeLabel="10 MB" acceptHint=".pdf,.jpg,.jpeg,.png" currentFileName={form.orderDocument || null} onUploaded={file => field('orderDocument', file.fileS3Key)} />
          {select('authorityType', 'Charge assignment', [{ id: 'FUNCTIONAL_ROLE', label: 'Functional role — e.g. CVO (no sanctioned post needed)' }, { id: 'POST', label: 'Additional charge of JCI post — MD / CMD / Director' }])}
          {form.authorityType === 'POST' ? select('postId', 'JCI post', (posts.data ?? []).map(p => ({ id: p.id, label: `${p.title} — ${p.businessPostCode}` })))
            : select('functionalRoleId', 'Functional role', assignableRoles.map(r => ({ id: r.id, label: r.roleName })))}
          {select('tadaScaleCode', 'Authorised TA/DA entitlement scale', (scales.data ?? []).map(s => ({ id: s.scaleCode, label: s.scaleCode })))}
          {input('bankName', 'Reimbursement bank')}{input('bankBranch', 'Branch')}{input('bankAccountNumber', 'Account number')}{input('bankIfsc', 'IFSC')}
          <DocumentUploadField label="Bank proof *" category="BANK_PROOF" maxSizeLabel="10 MB" acceptHint=".pdf,.jpg,.jpeg,.png" currentFileName={form.bankDocument || null} onUploaded={file => field('bankDocument', file.fileS3Key)} />
          <label className="flex items-center gap-2 text-sm"><input type="checkbox" required checked={form.bankVerified} onChange={event => field('bankVerified', event.target.checked)} />Bank details verified against supporting proof.</label>
        </div>
        {create.isError && <ErrorState message={describeApiError(create.error, 'External officer could not be onboarded.')} />}
        <div className="mt-5"><PrimaryButton type="submit" disabled={create.isPending || lookupsFailed || !form.orderDocument || !form.bankDocument}>{create.isPending ? 'Creating…' : 'Create External Officer & Charge'}</PrimaryButton></div>
      </form>
    </Card>}
    {tab === 'records' && <Card>
      <p className="mb-4 text-sm text-slate-600">Retain the officer's identity and login across successive tenures. Close the previous charge before recording a new appointment.</p>
      <label className="mb-4 block text-sm">Record a new tenure for an existing officer<select className={inputClass} value={renewing?.employeeId ?? ''} onChange={event => setRenewing(officers.data?.find(o => o.employeeId === Number(event.target.value)) ?? null)}><option value="">Select officer…</option>{officers.data?.filter(o => o.chargeClosed).map(o => <option key={o.employeeId} value={o.employeeId}>{o.employeeCode} — {o.employeeName}</option>)}</select></label>
      {renewing && <form className="mb-5 grid gap-3 rounded border p-4 md:grid-cols-2" onSubmit={event => { event.preventDefault(); renew.mutate() }}>
        {(['chargeFrom', 'chargeTo', 'orderReference', 'orderDate'] as const).map(key => <label key={key}>{key === 'chargeFrom' ? 'New charge commencement' : key === 'chargeTo' ? 'New charge end (optional)' : key === 'orderDate' ? 'Appointment order date' : 'New appointment order reference'}<input className={inputClass} type={key === 'orderReference' ? 'text' : 'date'} required={key !== 'chargeTo'} value={renewal[key]} onChange={event => setRenewal({ ...renewal, [key]: event.target.value })} /></label>)}
        <DocumentUploadField label="New appointment order" category="APPOINTMENT_ORDER" maxSizeLabel="10 MB" acceptHint=".pdf,.jpg,.jpeg,.png" currentFileName={renewal.orderDocument} onUploaded={file => setRenewal({ ...renewal, orderDocument: file.fileS3Key })} />
        <label>TA/DA entitlement scale<select required className={inputClass} value={renewal.tadaScaleCode} onChange={event => setRenewal({ ...renewal, tadaScaleCode: event.target.value })}><option value="">Select…</option>{scales.data?.map(s => <option key={s.scaleCode}>{s.scaleCode}</option>)}</select></label>
        <label>Charge assignment<select className={inputClass} value={renewal.authorityType} onChange={event => setRenewal({ ...renewal, authorityType: event.target.value })}><option value="FUNCTIONAL_ROLE">Functional Role</option><option value="POST">Additional Charge of Post</option></select></label>
        {renewal.authorityType === 'POST' ? <label>Post<select required className={inputClass} value={renewal.postId} onChange={event => setRenewal({ ...renewal, postId: event.target.value })}><option value="">Select…</option>{posts.data?.map(p => <option key={p.id} value={p.id}>{p.title} — {p.businessPostCode}</option>)}</select></label> : <label>Functional role<select required className={inputClass} value={renewal.functionalRoleId} onChange={event => setRenewal({ ...renewal, functionalRoleId: event.target.value })}><option value="">Select…</option>{assignableRoles.map(r => <option key={r.id} value={r.id}>{r.roleName}</option>)}</select></label>}
        {renew.isError && <ErrorState message={describeApiError(renew.error, 'New tenure could not be recorded.')} />}<div><PrimaryButton type="submit" disabled={renew.isPending || !renewal.orderDocument}>Record New Charge</PrimaryButton></div>
      </form>}
      {officers.isLoading && <LoadingState />}{officers.isError && <ErrorState message="Could not load external-officer records." />}
      <div className="overflow-x-auto"><table className="w-full text-left text-sm"><thead><tr><th>Officer</th><th>Parent organisation</th><th>Charge period</th><th>Login email</th><th>Action</th></tr></thead><tbody>{officers.data?.map(officer => <tr key={officer.employeeId} className="border-t"><td className="py-3">{officer.employeeCode} — {officer.employeeName}</td><td>{officer.parentOrganisation}</td><td>{formatDate(officer.chargeFrom)} — {officer.chargeTo ? formatDate(officer.chargeTo) : 'Until further orders'}</td><td>{officer.officialEmail}</td><td>{<button className="text-brand-forest underline" onClick={() => { setClosing(officer); setEndDate(officer.chargeClosed ? officer.chargeTo ?? '' : ''); setReimbursementUntil(officer.reimbursementUntil ?? '') }}>{officer.chargeClosed ? 'Review TA/DA access' : 'Relinquish charge'}</button>}</td></tr>)}</tbody></table></div>
      {closing && <form className="mt-4 rounded border p-4" onSubmit={event => { event.preventDefault(); close.mutate() }}><p className="mb-3 font-medium">Relinquish charge — {closing.employeeName}</p><p className="mb-3 text-sm">Approval access will end and active sessions will be revoked. Review pending approvals in the relevant workspaces and arrange reassignment before closing.</p><div className="grid gap-3 md:grid-cols-2"><label>Relinquishment date<input className={inputClass} type="date" required min={closing.chargeFrom} value={endDate} onChange={event => setEndDate(event.target.value)} /></label><label>Allow own unsettled TA/DA access until (optional)<input className={inputClass} type="date" min={endDate} value={reimbursementUntil} onChange={event => setReimbursementUntil(event.target.value)} /></label></div>{close.isError && <ErrorState message={describeApiError(close.error, 'Charge could not be closed.')} />}<div className="mt-3 flex gap-3"><PrimaryButton type="submit" disabled={close.isPending}>Confirm relinquishment</PrimaryButton><button type="button" onClick={() => setClosing(null)}>Cancel</button></div></form>}
    </Card>}
    {tab === 'reporting' && <ReportingAuthorityPanel roles={assignableRoles} posts={posts.data ?? []} />}
  </div>
}

function ReportingAuthorityPanel({ roles, posts }: { roles: FunctionalRoleMasterResponse[]; posts: PostLookupResult[] }) {
  const client = useQueryClient()
  const [form, setForm] = useState({ employeeId: '', purpose: 'REPORTING', authorityType: 'FUNCTIONAL_ROLE', roleId: '', postId: '', validFrom: '', validTo: '', orderReference: '' })
  const [endingId, setEndingId] = useState<number | null>(null)
  const [endingDate, setEndingDate] = useState('')
  const employees = useQuery({ queryKey: ['reporting-employees'], queryFn: async () => (await apiClient.get<Page<EmployeeResponse>>('/employees', { params: { size: 1000 } })).data.content })
  const mappings = useQuery({ queryKey: ['reporting-authorities'], queryFn: async () => (await apiClient.get<ReportingMapping[]>('/onboarding/reporting-authorities')).data })
  const save = useMutation({ mutationFn: async () => apiClient.post('/onboarding/reporting-authorities', { ...form, employeeId: Number(form.employeeId),
    postId: form.authorityType === 'POST' ? Number(form.postId) : null, roleId: form.authorityType === 'FUNCTIONAL_ROLE' ? form.roleId : null, validTo: form.validTo || null }),
    onSuccess: () => { client.invalidateQueries({ queryKey: ['reporting-authorities'] }); setForm({ ...form, orderReference: '' }) } })
  const end = useMutation({ mutationFn: async () => apiClient.post(`/onboarding/reporting-authorities/${endingId}/end`, { endDate: endingDate }), onSuccess: () => { setEndingId(null); client.invalidateQueries({ queryKey: ['reporting-authorities'] }) } })
  const field = (key: keyof typeof form, value: string) => setForm(previous => ({ ...previous, [key]: value }))
  return <Card><p className="mb-4 text-sm text-slate-600">For a VO reporting to CVO, select the VO and choose Functional Role → CVO. The effective role holder will be resolved without a sanctioned CVO post. Explicit mappings take precedence over the default reporting hierarchy.</p>
    <form className="grid gap-3 md:grid-cols-2" onSubmit={event => { event.preventDefault(); save.mutate() }}>
      <label>Mapping purpose<select className={inputClass} value={form.purpose} onChange={event => field('purpose', event.target.value)}><option value="REPORTING">Reporting Officer</option><option value="TOUR_SANCTION">External Officer Tour Sanction Authority</option></select></label>
      <label>Officer who reports *<select required className={inputClass} value={form.employeeId} onChange={event => field('employeeId', event.target.value)}><option value="">Select officer…</option>{employees.data?.map(e => <option key={e.id} value={e.id}>{e.employeeCode} — {e.fullName}</option>)}</select></label>
      <label>Reporting authority type *<select className={inputClass} value={form.authorityType} onChange={event => field('authorityType', event.target.value)}><option value="FUNCTIONAL_ROLE">Functional Role</option><option value="POST">Post</option></select></label>
      {form.authorityType === 'FUNCTIONAL_ROLE' ? <label>Reporting functional role *<select required className={inputClass} value={form.roleId} onChange={event => field('roleId', event.target.value)}><option value="">Select role…</option>{roles.map(r => <option value={r.id} key={r.id}>{r.roleName}</option>)}</select></label>
        : <label>Reporting post *<select required className={inputClass} value={form.postId} onChange={event => field('postId', event.target.value)}><option value="">Select post…</option>{posts.map(p => <option key={p.id} value={p.id}>{p.title} — {p.businessPostCode}</option>)}</select></label>}
      <label>Effective from *<input required className={inputClass} type="date" value={form.validFrom} onChange={event => field('validFrom', event.target.value)} /></label>
      <label>Effective to (optional)<input className={inputClass} type="date" min={form.validFrom} value={form.validTo} onChange={event => field('validTo', event.target.value)} /></label>
      <label>Order reference *<input required className={inputClass} value={form.orderReference} onChange={event => field('orderReference', event.target.value)} /></label>
      {save.isError && <ErrorState message={describeApiError(save.error, 'Reporting mapping could not be saved.')} />}<div><PrimaryButton type="submit" disabled={save.isPending}>Save Reporting Authority</PrimaryButton></div>
    </form>
    <div className="mt-6 overflow-x-auto"><table className="w-full text-left text-sm"><thead><tr><th>Officer</th><th>Authority / Purpose</th><th>Effective period</th><th>Order</th><th>Action</th></tr></thead><tbody>{mappings.data?.map(m => <tr key={m.id} className="border-t"><td className="py-3">{employees.data?.find(e => e.id === m.employeeId)?.fullName ?? m.employeeId}</td><td><span className="block text-xs text-slate-500">{m.purpose === 'TOUR_SANCTION' ? 'Tour Sanction' : 'Reporting Officer'}</span>{m.authorityType === 'POST' ? posts.find(p => p.id === m.postId)?.title ?? 'Post' : roles.find(r => r.id === m.roleId)?.roleName ?? 'Functional role'}</td><td>{formatDate(m.validFrom)} — {m.validTo ? formatDate(m.validTo) : 'Open-ended'}</td><td>{m.orderReference}</td><td>{!m.validTo && <button type="button" className="text-brand-forest underline" onClick={() => setEndingId(m.id)}>End mapping</button>}</td></tr>)}</tbody></table></div>
    {(employees.isError || mappings.isError) && <ErrorState message="Could not load reporting records." />}
    {endingId !== null && <form className="mt-4 flex gap-3" onSubmit={event => { event.preventDefault(); end.mutate() }}><label>End date<input required className={inputClass} type="date" value={endingDate} onChange={event => setEndingDate(event.target.value)} /></label><PrimaryButton type="submit" disabled={end.isPending}>End Reporting Mapping</PrimaryButton><button type="button" onClick={() => setEndingId(null)}>Cancel</button>{end.isError && <ErrorState message={describeApiError(end.error, 'Mapping could not be ended.')} />}</form>}
  </Card>
}
