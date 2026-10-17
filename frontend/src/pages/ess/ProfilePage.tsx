import { useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { formatDate } from '../../lib/date'
import { employeeInitials } from '../../lib/employeeName'
import { EditAddressModal } from '../../components/employee/EditAddressModal'
import { Badge, Card, ErrorState, LoadingState, PageHeader, SecondaryButton } from '../../components/common/ui'
import type { BankAccountChangeRequestSubmission, EmployeeAddressRequest, EmployeeAddressResponse, EmployeeBankAccountResponse, EmployeeResponse, FunctionalRoleAssignmentResponse, PermanentAddressChangeRequest, PermanentAddressProofUploadResponse } from '../../types/api'

export function ProfilePage() {
  const { employeeId: tokenEmployeeId, me } = useAuth()
  // Password-login sessions use an HttpOnly cookie, so the browser cannot decode its JWT.
  // /auth/me is the authoritative identity source for those sessions.
  const employeeId = me?.employeeId ?? tokenEmployeeId
  const [editingAddress, setEditingAddress] = useState(false)
  const [requestingPermanentAddress, setRequestingPermanentAddress] = useState(false)
  const [permanentReason, setPermanentReason] = useState('')
  const [permanentProof, setPermanentProof] = useState<File | null>(null)
  const [permanentDraft, setPermanentDraft] = useState<EmployeeAddressRequest | null>(null)
  const [requestingBankAccount, setRequestingBankAccount] = useState(false)
  const [editingContact, setEditingContact] = useState(false)
  const [contact, setContact] = useState({ personalEmail: '', phone: '' })
  const [bankRequest, setBankRequest] = useState<BankAccountChangeRequestSubmission>({ bankName: '', bankBranch: '', bankAccountNumber: '', reenterBankAccountNumber: '', bankIfsc: '', reason: '' })
  const [changingPassword, setChangingPassword] = useState(false)
  const [passwords, setPasswords] = useState({ currentPassword: '', newPassword: '', confirmPassword: '' })
  const [passwordMessage, setPasswordMessage] = useState<string | null>(null)
  const [showPasswords, setShowPasswords] = useState(false)
  const changePassword = useMutation({
    mutationFn: async () => apiClient.post('/auth/change-password', passwords),
    onSuccess: () => { setPasswordMessage('Password changed successfully.'); setPasswords({ currentPassword: '', newPassword: '', confirmPassword: '' }) },
    onError: () => setPasswordMessage('Could not change password. Check your current password and try again.'),
  })
  const updateContact = useMutation({ mutationFn: async () => apiClient.put('/v1/ess/contact', contact), onSuccess: () => { setEditingContact(false); dataQuery.refetch() } })
  const submitBankRequest = useMutation({ mutationFn: async () => apiClient.post('/v1/ess/bank-account/change-requests', bankRequest), onSuccess: () => { setRequestingBankAccount(false); bankAccountsQuery.refetch() } })
  const permanentRequestsQuery = useQuery({ queryKey: ['permanent-address-requests'], queryFn: async () => (await apiClient.get<PermanentAddressChangeRequest[]>('/v1/ess/permanent-address-change-requests')).data, enabled: employeeId !== null })
  const submitPermanentAddress = useMutation({ mutationFn: async () => {
    if (!permanentProof || !permanentDraft) throw new Error('Supporting address proof and address details are required.')
    const body = new FormData(); body.append('file', permanentProof)
    const evidence = (await apiClient.post<PermanentAddressProofUploadResponse>('/v1/ess/permanent-address-change-requests/evidence', body)).data
    const proposedAddress: EmployeeAddressRequest = { ...permanentDraft, addressType: 'PERMANENT' }
    return apiClient.post('/v1/ess/permanent-address-change-requests', { proposedAddress, reason: permanentReason, evidenceDocumentId: evidence.documentId })
  }, onSuccess: () => { setRequestingPermanentAddress(false); setPermanentReason(''); setPermanentProof(null); permanentRequestsQuery.refetch() } })

  const dataQuery = useQuery({
    queryKey: ['employee', employeeId],
    queryFn: async () => (await apiClient.get<EmployeeResponse>(`/employees/${employeeId}`)).data,
    enabled: employeeId !== null,
  })
  const { data, isLoading, isError } = dataQuery

  const addressesQuery = useQuery({
    queryKey: ['employee-addresses', employeeId],
    queryFn: async () =>
      (await apiClient.get<EmployeeAddressResponse[]>(`/v1/employees/${employeeId}/addresses`)).data,
    enabled: employeeId !== null,
  })

  const bankAccountsQuery = useQuery({
    queryKey: ['employee-bank-accounts', employeeId],
    queryFn: async () =>
      (await apiClient.get<EmployeeBankAccountResponse[]>(`/v1/employees/${employeeId}/bank-accounts`)).data,
    enabled: employeeId !== null,
  })

  const functionalRolesQuery = useQuery({
    queryKey: ['employee-functional-roles', employeeId],
    queryFn: async () =>
      (
        await apiClient.get<FunctionalRoleAssignmentResponse[]>('/v1/master/functional-roles/assignments', {
          params: { employeeId, activeOnly: true },
        })
      ).data,
    enabled: employeeId !== null,
  })

  const presentAddress = addressesQuery.data?.find((a) => a.addressType === 'PRESENT') ?? null
  const permanentAddress = addressesQuery.data?.find((a) => a.addressType === 'PERMANENT') ?? null

  return (
    <div>
      <PageHeader title="My Profile" />

      {isLoading && <LoadingState />}
      {isError && <ErrorState message="Could not load your profile." />}
      {!employeeId && <ErrorState message="We could not resolve your employee profile from the current session." />}

      {data && (
        <Card className="mx-auto max-w-2xl">
          <div className="mb-4 flex items-center gap-4">
            <div className="flex h-16 w-16 items-center justify-center rounded-full bg-brand-forest text-xl font-semibold text-white">
              {employeeInitials(data.firstName, data.lastName)}
            </div>
            <div>
              <h2 className="text-lg font-semibold text-slate-800">{data.fullName}</h2>
              <p className="text-sm text-slate-500">{data.employeeCode}</p>
            </div>
            <Badge tone={data.status === 'ACTIVE' ? 'success' : 'neutral'} className="ml-auto">
              {data.status}
            </Badge>
          </div>

          <dl className="grid grid-cols-1 gap-x-6 gap-y-3 text-sm sm:grid-cols-2">
            <Field label="Personal Email" value={data.personalEmail} />
            <Field label="Personal Mobile" value={data.phone} />
            <Field label="Official Email" value={data.officialEmail ?? '—'} />
            <Field label="Date of Joining" value={formatDate(data.dateOfJoining)} />
            <Field label="Date of Birth" value={formatDate(data.dateOfBirth)} />
            <Field label="Department" value={data.departmentName} />
            <Field label="Designation" value={data.designationTitle} />
            <Field label="Regional Office" value={data.roName ?? '—'} />
            <Field label="DPC" value={data.dpcName ?? '—'} />
            <Field label="Office Type" value={data.officeType ?? '—'} />
            <Field label="Pay Scale" value={data.payScaleGrade ?? '—'} />
            <Field label="CPF Account No." value={data.cpfAcNo ?? '—'} />
            <Field label="UAN" value={data.uanNo ?? '—'} />
            <Field label="PAN" value={data.panNumber} />
            <Field label="Aadhaar" value={data.aadhaarRefNumber ?? '—'} />
            <Field label="Gender" value={data.gender.replaceAll('_', ' ')} />
            <Field label="Marital Status" value={data.maritalStatus.replaceAll('_', ' ')} />
            <Field label="Blood Group" value={data.bloodGroup?.replaceAll('_', ' ') ?? '—'} />
            <Field label="Nationality" value={data.nationality} />
            <Field label="Official Mobile" value={data.officialMobile ?? '—'} />
            <Field label="Religion" value={data.religionLabel ?? 'Not declared'} />
            <Field label="National Minority Classification" value={data.nationalMinorityClassification?.replaceAll('_', ' ') ?? 'NOT DETERMINABLE'} />
            <Field label="Mother Language" value={data.motherLanguageLabel ?? 'Not declared'} />
            <Field label="Height" value={data.heightFeet != null && data.heightInches != null ? `${data.heightFeet} ft ${data.heightInches} in` : 'Not declared'} />
            <Field label="Personal Mark of Identification" value={data.personalMarkOfIdentification ?? 'Not declared'} />
            <Field label="Post" value={data.postTitle ?? data.postCode ?? '—'} />
          </dl>
          <div className="mt-3"><SecondaryButton onClick={() => { setContact({ personalEmail: data.personalEmail, phone: data.phone }); setEditingContact(true) }}>Edit Contact</SecondaryButton></div>
          {editingContact && <form className="mt-3 space-y-2 rounded bg-slate-50 p-3" onSubmit={(e) => { e.preventDefault(); updateContact.mutate() }}><label className="block text-sm">Personal email<input required type="email" value={contact.personalEmail} onChange={e => setContact({ ...contact, personalEmail: e.target.value })} className="mt-1 w-full rounded border p-2" /></label><label className="block text-sm">Personal mobile<input required value={contact.phone} onChange={e => setContact({ ...contact, phone: e.target.value })} className="mt-1 w-full rounded border p-2" /></label><p className="text-xs text-slate-500">Official contact details cannot be changed here.</p>{updateContact.isError && <p className="text-sm text-red-700">Contact could not be updated. Please check the values and try again.</p>}<SecondaryButton type="submit" disabled={updateContact.isPending}>{updateContact.isPending ? 'Saving…' : 'Save contact'}</SecondaryButton></form>}

          <hr className="my-4 border-slate-100" />

          <div className="mb-2 flex items-center justify-between">
            <p className="text-xs font-semibold uppercase tracking-wide text-slate-500">Address</p>
            <div className="flex gap-2"><SecondaryButton onClick={() => setEditingAddress(true)}>Edit Present Address</SecondaryButton><SecondaryButton onClick={() => { setPermanentDraft(permanentAddress ?? { addressType: 'PERMANENT', addressLine1: '', addressLine2: '', postOffice: '', policeStation: '', city: '', district: '', state: '', pinCode: '' }); setRequestingPermanentAddress(true) }}>Request Permanent Change</SecondaryButton></div>
          </div>

          <dl className="grid grid-cols-1 gap-x-6 gap-y-3 text-sm sm:grid-cols-2">
            <Field label="Present Address" value={joinAddress(presentAddress)} />
            <Field label="Permanent Address" value={joinAddress(permanentAddress)} />
          </dl>
          <p className="mt-2 text-xs text-slate-500">Permanent Address changes require supporting proof and Personnel approval.</p>
          {(permanentRequestsQuery.data ?? []).length > 0 && <div className="mt-3 space-y-1 text-sm"><p className="font-medium text-slate-700">Permanent Address request history</p>{permanentRequestsQuery.data?.map(r => <p key={r.id} className="text-slate-500">{r.requestNumber}: {r.status.replace('_', ' ')}</p>)}</div>}

          <div className="mt-4 flex items-center gap-2">
            <span className="text-sm text-slate-400">Geofence:</span>
            <Badge tone={data.geofenceExempted ? 'warning' : 'neutral'}>{data.geofenceExempted ? 'Exempted' : 'Enforced'}</Badge>
          </div>

          <hr className="my-4 border-slate-100" />
          <div className="flex items-center justify-between">
            <div><p className="text-xs font-semibold uppercase tracking-wide text-slate-500">Password</p><p className="text-sm text-slate-500">Use your current password to choose a new one.</p></div>
            <SecondaryButton onClick={() => { setChangingPassword((open) => !open); setPasswordMessage(null) }}>Change Password</SecondaryButton>
          </div>
          {changingPassword && <form className="mt-4 space-y-3 rounded-md bg-slate-50 p-4" onSubmit={(event) => { event.preventDefault(); setPasswordMessage(null); if (passwords.newPassword !== passwords.confirmPassword) { setPasswordMessage('New password and confirmation must match.'); return } if (passwords.newPassword === passwords.currentPassword) { setPasswordMessage('Your new password must be different from the current password.'); return } changePassword.mutate() }}>
            <p className="text-sm text-slate-600">Use 12–128 characters. Your current session stays active after a successful change.</p>
            <label className="block text-sm font-medium text-slate-700">Current Password<input type={showPasswords ? 'text' : 'password'} required autoComplete="current-password" value={passwords.currentPassword} onChange={(event) => setPasswords({ ...passwords, currentPassword: event.target.value })} className="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm" /></label>
            <label className="block text-sm font-medium text-slate-700">New Password<input type={showPasswords ? 'text' : 'password'} required minLength={12} maxLength={128} autoComplete="new-password" value={passwords.newPassword} onChange={(event) => setPasswords({ ...passwords, newPassword: event.target.value })} className="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm" /></label>
            <label className="block text-sm font-medium text-slate-700">Confirm New Password<input type={showPasswords ? 'text' : 'password'} required minLength={12} maxLength={128} autoComplete="new-password" value={passwords.confirmPassword} onChange={(event) => setPasswords({ ...passwords, confirmPassword: event.target.value })} className="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm" /></label>
            <label className="flex items-center gap-2 text-sm text-slate-600"><input type="checkbox" checked={showPasswords} onChange={(event) => setShowPasswords(event.target.checked)} /> Show passwords</label>
            {passwordMessage && <p className="text-sm text-slate-600">{passwordMessage}</p>}
            <SecondaryButton type="submit" disabled={changePassword.isPending}>{changePassword.isPending ? 'Changing…' : 'Save New Password'}</SecondaryButton>
          </form>}

          <hr className="my-4 border-slate-100" />

          <div className="mb-2 flex items-center justify-between">
            <p className="text-xs font-semibold uppercase tracking-wide text-slate-500">Bank Accounts</p>
            <SecondaryButton onClick={() => setRequestingBankAccount(true)}>Request Change</SecondaryButton>
          </div>

          {bankAccountsQuery.data && bankAccountsQuery.data.length === 0 && (
            <p className="text-sm text-slate-400">No bank account on record.</p>
          )}
          <div className="space-y-2">
            {(bankAccountsQuery.data ?? []).map((account) => (
              <div key={account.id} className="flex items-center justify-between rounded-md border border-slate-200 px-3 py-2 text-sm">
                <div>
                  <p className="font-medium text-slate-700">
                    {account.bankName} - {account.bankBranch}
                  </p>
                  <p className="text-xs text-slate-400">
                    A/C {maskAccount(account.bankAccountNumber)} &middot; {account.bankIfsc}
                  </p>
                </div>
                <div className="flex items-center gap-2">
                  {account.primaryDisbursal && <Badge tone="brand">Primary</Badge>}
                  <Badge tone={account.status === 'ACTIVE' ? 'success' : 'neutral'}>{account.status.replace('_', ' ')}</Badge>
                </div>
              </div>
            ))}
          </div>
        </Card>
      )}

      {me && (
        <Card className="mx-auto mt-4 max-w-2xl">
          <p className="text-xs font-semibold uppercase tracking-wide text-slate-500">My Roles &amp; Access</p>
          <p className="mt-1 text-sm text-slate-500">Your current HRMS access is determined by the roles and permissions below.</p>
          <div className="mt-4 flex flex-wrap gap-2">
            {me.roles.map((role) => <Badge key={role} tone="brand">{role.replace(/_/g, ' ')}</Badge>)}
          </div>
          <details className="mt-4 rounded-md border border-slate-200 p-3">
            <summary className="cursor-pointer text-sm font-medium text-slate-700">Technical permission details ({me.permissions.length})</summary>
            <div className="mt-3 flex flex-wrap gap-2">{me.permissions.map((permission) => <Badge key={permission} tone="neutral">{permission}</Badge>)}</div>
          </details>
        </Card>
      )}

      {functionalRolesQuery.data && functionalRolesQuery.data.length > 0 && (
        <Card className="mx-auto mt-4 max-w-2xl">
          <p className="mb-3 text-xs font-semibold uppercase tracking-wide text-slate-500">Ex-Officio &amp; Statutory Appointments</p>
          <div className="space-y-2">
            {functionalRolesQuery.data.map((role) => (
              <div key={role.id} className="flex items-center justify-between rounded-md border border-slate-200 px-3 py-2">
                <div>
                  <p className="text-sm font-medium text-slate-700">{role.roleName}</p>
                  <p className="text-xs text-slate-400">
                    {[role.departmentName, role.officeName, role.zoneCode ? `Zone ${role.zoneCode}` : null].filter(Boolean).join(' / ') ||
                      'Organization-wide'}{' '}
                    · Order {role.officeOrderRef}
                  </p>
                </div>
                <Badge tone="brand">{role.roleCategory}</Badge>
              </div>
            ))}
          </div>
        </Card>
      )}

      {editingAddress && data && (
        <EditAddressModal
          employeeId={data.id}
          presentAddress={presentAddress}
          permanentAddress={permanentAddress}
          onClose={() => setEditingAddress(false)}
        />
      )}

      {requestingBankAccount && <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4"><form className="w-full max-w-lg space-y-3 rounded-lg bg-white p-5" onSubmit={(e) => { e.preventDefault(); submitBankRequest.mutate() }}><h2 className="text-lg font-semibold">Request Bank Account Change</h2><p className="text-sm text-slate-600">Submitting this request does not change your salary-disbursement account until Personnel approves it.</p>{(['bankName','bankBranch','bankAccountNumber','reenterBankAccountNumber','bankIfsc','reason'] as const).map(key => <label key={key} className="block text-sm capitalize">{key.replace(/([A-Z])/g, ' $1')}<input required value={bankRequest[key]} onChange={e => setBankRequest({ ...bankRequest, [key]: e.target.value })} className="mt-1 w-full rounded border p-2" /></label>)}{submitBankRequest.isError && <p className="text-sm text-red-700">The request could not be submitted. A pending request may already exist.</p>}<div className="flex gap-2"><SecondaryButton type="submit" disabled={submitBankRequest.isPending}>{submitBankRequest.isPending ? 'Submitting…' : 'Submit request'}</SecondaryButton><SecondaryButton type="button" onClick={() => setRequestingBankAccount(false)}>Cancel</SecondaryButton></div></form></div>}
      {requestingPermanentAddress && permanentDraft && <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4"><form className="w-full max-w-lg space-y-3 rounded-lg bg-white p-5" onSubmit={e => { e.preventDefault(); submitPermanentAddress.mutate() }}><h2 className="text-lg font-semibold">Request Permanent Address Change</h2><p className="text-sm text-slate-600">Your recorded Permanent Address remains unchanged until Personnel approves this request.</p>{(['addressLine1','city','district','state','pinCode'] as const).map(key => <label key={key} className="block text-sm">{key.replace(/([A-Z])/g, ' $1')}<input required value={permanentDraft[key] ?? ''} onChange={e => setPermanentDraft({ ...permanentDraft, [key]: e.target.value })} className="mt-1 w-full rounded border p-2" /></label>)}<label className="block text-sm">Reason<textarea required maxLength={2000} value={permanentReason} onChange={e => setPermanentReason(e.target.value)} className="mt-1 w-full rounded border p-2" /></label><label className="block text-sm">Supporting address proof<input required type="file" accept="application/pdf,image/jpeg,image/png" onChange={e => setPermanentProof(e.target.files?.[0] ?? null)} className="mt-1 block w-full" /></label>{submitPermanentAddress.isError && <p className="text-sm text-red-700">A reason and valid proof are required. You may already have a pending request.</p>}<div className="flex gap-2"><SecondaryButton type="submit" disabled={submitPermanentAddress.isPending}>{submitPermanentAddress.isPending ? 'Submitting…' : 'Submit request'}</SecondaryButton><SecondaryButton type="button" onClick={() => setRequestingPermanentAddress(false)}>Cancel</SecondaryButton></div></form></div>}
    </div>
  )
}

function maskAccount(value: string): string { return value.length <= 4 ? '•'.repeat(value.length) : `${'•'.repeat(value.length - 4)}${value.slice(-4)}` }

function joinAddress(address: EmployeeAddressResponse | null): string {
  if (!address) return '—'
  const parts = [address.addressLine1, address.addressLine2, address.city, address.district, address.state, address.pinCode]
  const filtered = parts.filter((part): part is string => Boolean(part && part.trim()))
  return filtered.length > 0 ? filtered.join(', ') : '—'
}

function Field({ label, value }: { label: string; value: string }) {
  return (
    <div>
      <dt className="text-slate-400">{label}</dt>
      <dd className="font-medium text-slate-700">{value}</dd>
    </div>
  )
}
