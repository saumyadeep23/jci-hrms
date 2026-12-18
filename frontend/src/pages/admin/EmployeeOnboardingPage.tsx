import { useMemo, useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { BookOpen, Users, UserCheck } from 'lucide-react'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { ErrorState, LoadingState, PageHeader } from '../../components/common/ui'
import { BiometricReviewQueue } from '../../components/attendance/BiometricReviewQueue'
import { DeviceReviewQueue } from '../../components/attendance/DeviceReviewQueue'

interface EmployeeOnboardingSummary {
  employeeId: number
  /** ApplicationUser ID; intentionally distinct from employeeId. */
  userId: number | null
  invitationId: number | null
  invitationStatus: string | null
  employeeCode: string
  employeeName: string
  designation: string
  personalEmail?: string | null
  officialEmail: string | null
  officialAccountEligible?: boolean
  location: string
  onboardingStatus: string
  accountStatus: string | null
  onboarded: boolean
}

export function EmployeeOnboardingPage() {
  const { hasPermission, me } = useAuth()
  const [tab, setTab] = useState<'access' | 'biometric' | 'device'>('access')
  const [view, setView] = useState<'all' | 'onboarded'>('all')
  const [search, setSearch] = useState('')
  const [status, setStatus] = useState('ALL')
  const [page, setPage] = useState(1)
  const [pageSize, setPageSize] = useState(10)
  const [selected, setSelected] = useState<EmployeeOnboardingSummary | null>(null)
  const [initialRoles, setInitialRoles] = useState<Array<{ roleCode: string; scopeType: string }>>([])
  const [accessUserId, setAccessUserId] = useState<number | null>(null)
  const [manageUserId, setManageUserId] = useState<number | null>(null)
  const [showRoleReference, setShowRoleReference] = useState(false)
  const [resetTarget, setResetTarget] = useState<EmployeeOnboardingSummary | null>(null)
  const [unlockTarget, setUnlockTarget] = useState<EmployeeOnboardingSummary | null>(null)
  const directory = useQuery({
    queryKey: ['employee-onboarding-directory'],
    queryFn: async () => (await apiClient.get<EmployeeOnboardingSummary[]>('/admin/users/onboarding-directory')).data,
  })
  const roleCatalogue = useQuery({
    queryKey: ['rbac-role-catalogue'],
    queryFn: async () => (await apiClient.get<RoleCatalogueItem[]>('/admin/roles')).data,
    enabled: showRoleReference || manageUserId !== null || (selected !== null && hasPermission('USER_ROLE_ASSIGN')),
  })
  const access = useQuery({
    queryKey: ['rbac-user-access', accessUserId],
    queryFn: async () => (await apiClient.get<UserAccessResponse>(`/admin/users/${accessUserId}/access`)).data,
    enabled: accessUserId !== null,
  })
  const managedAccess = useQuery({ queryKey: ['rbac-managed-user-access', manageUserId], queryFn: async () => (await apiClient.get<UserAccessResponse>(`/admin/users/${manageUserId}/access`)).data, enabled: manageUserId !== null })
  const invite = useMutation({
    mutationFn: async ({ employeeId, additionalRoles }: { employeeId: number; additionalRoles: Array<{ roleCode: string; scopeType: string }> }) => apiClient.post(`/admin/onboarding/invite/${employeeId}`, { additionalRoles }),
    onSuccess: () => { setSelected(null); setInitialRoles([]); directory.refetch() },
  })
  const assignRole = useMutation({ mutationFn: async (payload: { roleCode: string; scopeType: string }) => apiClient.post('/admin/users/roles', { userId: manageUserId, ...payload, scopeValue: null, reason: 'Assigned through employee administration' }), onSuccess: () => { managedAccess.refetch(); directory.refetch() } })
  const revokeRole = useMutation({ mutationFn: async (assignmentId: number) => apiClient.delete(`/admin/users/roles/${assignmentId}`), onSuccess: () => { managedAccess.refetch(); directory.refetch() } })
  const resendInvitation = useMutation({ mutationFn: async (invitationId: number) => apiClient.post(`/admin/onboarding/${invitationId}/resend`), onSuccess: () => directory.refetch() })
  const passwordReset = useMutation({ mutationFn: async (userId: number) => (await apiClient.post<AdminPasswordResetResponse>(`/admin/users/${userId}/password-reset`)).data, onSuccess: () => setResetTarget(null) })
  const unlockAccount = useMutation({ mutationFn: async ({ userId, reason }: { userId: number; reason: string }) => apiClient.post(`/admin/users/${userId}/unlock`, { reason }), onSuccess: () => { setUnlockTarget(null); directory.refetch() } })
  const rows = useMemo(() => (directory.data ?? []).filter((employee) => {
    const needle = search.trim().toLowerCase()
    return (view === 'all' || employee.onboarded) && (status === 'ALL' || employee.onboardingStatus === status)
      && (!needle || [employee.employeeCode, employee.employeeName, employee.designation, employee.personalEmail ?? '', employee.officialEmail ?? '', employee.location, employee.onboardingStatus]
        .some((value) => value.toLowerCase().includes(needle)))
  }), [directory.data, search, status, view])
  const onboardedCount = directory.data?.filter((employee) => employee.onboarded).length ?? 0
  const pendingCount = directory.data?.filter((employee) => employee.onboardingStatus.includes('pending')).length ?? 0
  const notOnboardedCount = directory.data?.filter((employee) => !employee.onboarded).length ?? 0
  const pageCount = Math.max(1, Math.ceil(rows.length / pageSize))
  const visibleRows = rows.slice((Math.min(page, pageCount) - 1) * pageSize, Math.min(page, pageCount) * pageSize)

  const showBiometricTab = hasPermission('BIOMETRIC_REVIEW_VIEW')
  const showDeviceTab = hasPermission('DEVICE_REVIEW_VIEW')

  return <div>
    <PageHeader title="User Onboarding and Biometric Registration" description="Manage employee account setup, access roles, and administrative password resets." />
    <div className="mb-4 flex gap-2">
      <button type="button" onClick={() => setTab('access')} className={`rounded-full px-3 py-1.5 text-xs font-medium transition-colors ${tab === 'access' ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600'}`}>Access</button>
      {showBiometricTab && <button type="button" onClick={() => setTab('biometric')} className={`rounded-full px-3 py-1.5 text-xs font-medium transition-colors ${tab === 'biometric' ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600'}`}>Biometric Review</button>}
      {showDeviceTab && <button type="button" onClick={() => setTab('device')} className={`rounded-full px-3 py-1.5 text-xs font-medium transition-colors ${tab === 'device' ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600'}`}>Device Review</button>}
    </div>
    {tab === 'biometric' && showBiometricTab && <BiometricReviewQueue />}
    {tab === 'device' && showDeviceTab && <DeviceReviewQueue />}
    {tab === 'access' && <>
    {directory.isLoading && <LoadingState />}
    {directory.isError && <ErrorState message="Could not load the employee onboarding directory." />}
    {directory.data && <>
      <div className="mb-5 grid gap-3 sm:grid-cols-2 lg:grid-cols-4"><Summary label="Total employees" value={directory.data.length} /><Summary label="Onboarded" value={onboardedCount} /><Summary label="Pending" value={pendingCount} /><Summary label="Not onboarded" value={notOnboardedCount} /></div>
      <div className="mb-4 flex flex-wrap items-center gap-3">
        <button onClick={() => setView('all')} className={`flex items-center gap-2 rounded-md px-3 py-2 text-sm font-medium ${view === 'all' ? 'bg-brand-forest text-white' : 'border border-slate-300 text-slate-600'}`}>
          <Users size={16} /> All employees ({directory.data.length})
        </button>
        <button onClick={() => setView('onboarded')} className={`flex items-center gap-2 rounded-md px-3 py-2 text-sm font-medium ${view === 'onboarded' ? 'bg-brand-forest text-white' : 'border border-slate-300 text-slate-600'}`}>
          <UserCheck size={16} /> Onboarded users ({onboardedCount})
        </button>
        <button onClick={() => setShowRoleReference(true)} className="flex items-center gap-2 rounded-md border border-brand-forest px-3 py-2 text-sm font-medium text-brand-forest"><BookOpen size={16} /> Role &amp; Access Reference</button>
        <select value={status} onChange={(event) => { setStatus(event.target.value); setPage(1) }} className="rounded-md border border-slate-300 px-3 py-2 text-sm"><option value="ALL">All statuses</option><option value="Not invited">Not invited</option><option value="Invitation pending">Invitation pending</option><option value="Password setup pending">Password setup pending</option><option value="Password set">Password set</option></select>
        <input value={search} onChange={(event) => { setSearch(event.target.value); setPage(1) }} placeholder="Search employees..." className="ml-auto w-full rounded-md border border-slate-300 px-3 py-2 text-sm sm:w-72" />
        <button onClick={() => { setSearch(''); setStatus('ALL'); setPage(1) }} className="text-sm font-medium text-brand-forest hover:underline">Clear filters</button>
      </div>
      <div className="overflow-x-auto rounded-lg border border-slate-200 bg-white">
        <table className="w-full text-left text-sm"><thead className="bg-slate-50 text-xs uppercase text-slate-500"><tr><th className="px-4 py-3">Employee code</th><th className="px-4 py-3">Employee name</th><th className="px-4 py-3">Designation</th><th className="px-4 py-3">Onboarding e-mail</th><th className="px-4 py-3">Onboarding status</th><th className="px-4 py-3">Action</th></tr></thead>
          <tbody>{visibleRows.map((employee) => <tr key={employee.employeeId} className="border-t border-slate-100"><td className="px-4 py-3 font-medium text-slate-700">{employee.employeeCode}</td><td className="px-4 py-3">{employee.employeeName}</td><td className="px-4 py-3">{employee.designation}</td><td className="px-4 py-3">{onboardingEmail(employee) ?? <span className="text-amber-700">Valid onboarding email required (personal email cannot use @jci.gov.in)</span>}</td><td className="px-4 py-3"><span className={`rounded-full px-2.5 py-1 text-xs font-medium ${employee.onboarded ? 'bg-emerald-50 text-emerald-700' : 'bg-amber-50 text-amber-700'}`}>{employee.onboardingStatus === 'Invitation pending' ? 'Awaiting Activation' : employee.onboardingStatus}</span></td><td className="px-4 py-3"><div className="flex flex-wrap gap-3">{employee.userId !== null && hasPermission('USER_VIEW') && <button onClick={() => setAccessUserId(employee.userId)} className="font-medium text-brand-forest hover:underline">View Access</button>}{employee.accountStatus === 'INVITED' && employee.invitationId !== null && hasPermission('USER_INVITE_RESEND') && <button disabled={resendInvitation.isPending} onClick={() => resendInvitation.mutate(employee.invitationId!)} className="font-medium text-brand-forest hover:underline disabled:text-slate-400">{resendInvitation.isPending ? 'Resending…' : 'Resend Invitation'}</button>}{canResetPassword(employee, me?.userId ?? null, hasPermission('USER_PASSWORD_RESET')) && <button onClick={() => setResetTarget(employee)} className="font-medium text-brand-forest hover:underline">Reset Password</button>}{employee.accountStatus === 'LOCKED' && employee.userId !== null && hasPermission('USER_UNLOCK') && <button onClick={() => setUnlockTarget(employee)} className="font-medium text-amber-700 hover:underline">Unlock Account</button>}{!employee.onboarded && employee.userId === null && hasPermission('USER_INVITE') && <button disabled={!onboardingEmail(employee)} onClick={() => setSelected(employee)} className="font-medium text-brand-forest hover:underline disabled:cursor-not-allowed disabled:text-slate-400">Onboard employee</button>}{employee.userId !== null && hasPermission('USER_ROLE_ASSIGN') && employee.userId !== me?.userId && <button onClick={() => setManageUserId(employee.userId)} className="font-medium text-brand-forest hover:underline">Manage Roles</button>}{employee.userId === null && !hasPermission('USER_INVITE') && <span className="text-slate-400">—</span>}</div></td></tr>)}</tbody>
        </table>
        {rows.length === 0 && <p className="p-6 text-center text-sm text-slate-500">No employees match this view.</p>}
      </div>
      <div className="mt-3 flex items-center gap-3 text-sm text-slate-600"><span>Page {Math.min(page, pageCount)} of {pageCount}</span><button disabled={page <= 1} onClick={() => setPage(page - 1)} className="rounded border px-3 py-1 disabled:opacity-40">Previous</button><button disabled={page >= pageCount} onClick={() => setPage(page + 1)} className="rounded border px-3 py-1 disabled:opacity-40">Next</button><select value={pageSize} onChange={(event) => { setPageSize(Number(event.target.value)); setPage(1) }} className="rounded border px-2 py-1"><option value="10">10 / page</option><option value="25">25 / page</option><option value="50">50 / page</option></select></div>
      {selected && <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/40 p-4"><div className="max-h-[90vh] w-full max-w-xl overflow-y-auto rounded-lg bg-white p-6 shadow-xl"><h2 className="text-lg font-semibold text-slate-800">Onboard Employee</h2><dl className="mt-3 grid grid-cols-2 gap-2 text-sm"><dt className="text-slate-500">Employee Code</dt><dd>{selected.employeeCode}</dd><dt className="text-slate-500">Employee Name</dt><dd>{selected.employeeName}</dd><dt className="text-slate-500">Designation</dt><dd>{selected.designation}</dd><dt className="text-slate-500">Onboarding Email</dt><dd>{onboardingEmail(selected)}</dd></dl><section className="mt-5 rounded-md bg-slate-50 p-4"><p className="text-xs font-semibold uppercase text-slate-500">Initial Access</p><p className="mt-2 font-medium text-slate-800">USER <span className="ml-2 rounded bg-emerald-100 px-2 py-1 text-xs text-emerald-800">Required</span></p><p className="text-sm text-slate-600">Employee Self Service · Scope: SELF</p></section>{!supportsOfficialAccess(selected) && <p className="mt-3 text-sm text-slate-600">Personal email accounts are limited to USER access with SELF scope.</p>}{supportsOfficialAccess(selected) && hasPermission('USER_ROLE_ASSIGN') && <InitialRolesPicker catalogue={roleCatalogue.data ?? []} loading={roleCatalogue.isLoading} selections={initialRoles} onChange={setInitialRoles} />}{invite.isError && <p className="mt-2 text-sm text-red-600">The invitation could not be sent. Please check the employee record and try again.</p>}<div className="mt-5 flex justify-end gap-2"><button onClick={() => { setSelected(null); setInitialRoles([]) }} className="rounded border px-3 py-2 text-sm">Cancel</button><button disabled={invite.isPending} onClick={() => invite.mutate({ employeeId: selected.employeeId, additionalRoles: supportsOfficialAccess(selected) ? initialRoles : [] })} className="rounded bg-brand-forest px-3 py-2 text-sm font-medium text-white disabled:opacity-50">{invite.isPending ? 'Sending…' : 'Send invitation'}</button></div></div></div>}
      {accessUserId !== null && <AccessDialog data={access.data} loading={access.isLoading} failed={access.isError} onClose={() => setAccessUserId(null)} />}
      {showRoleReference && <RoleReferenceDialog data={roleCatalogue.data} loading={roleCatalogue.isLoading} failed={roleCatalogue.isError} onClose={() => setShowRoleReference(false)} />}
      {manageUserId !== null && <ManageRolesDialog data={managedAccess.data} loading={managedAccess.isLoading || roleCatalogue.isLoading} failed={managedAccess.isError || roleCatalogue.isError} catalogue={roleCatalogue.data ?? []} mutationFailed={assignRole.isError || revokeRole.isError} onClose={() => setManageUserId(null)} onAssign={(roleCode, scopeType) => assignRole.mutate({ roleCode, scopeType })} onRevoke={(assignmentId) => revokeRole.mutate(assignmentId)} />}
      {resetTarget && <ResetPasswordDialog employee={resetTarget} pending={passwordReset.isPending} failed={passwordReset.isError} onClose={() => setResetTarget(null)} onConfirm={() => passwordReset.mutate(resetTarget.userId!)} />}
      {unlockTarget && <UnlockAccountDialog employee={unlockTarget} pending={unlockAccount.isPending} failed={unlockAccount.isError} onClose={() => setUnlockTarget(null)} onConfirm={(reason) => unlockAccount.mutate({ userId: unlockTarget.userId!, reason })} />}
    </>}
    </>}
  </div>
}

function Summary({ label, value }: { label: string; value: number }) { return <div className="rounded-lg border border-slate-200 bg-white p-4"><p className="text-xs font-semibold uppercase text-slate-500">{label}</p><p className="mt-1 text-2xl font-semibold text-brand-forest">{value}</p></div> }
function supportsOfficialAccess(employee: EmployeeOnboardingSummary): boolean { return employee.officialAccountEligible === true || isOfficialEmail(employee.officialEmail) }
function isOfficialEmail(email: string | null): boolean { return Boolean(email && /^[^@\s]+@jcimail\.in$/i.test(email.trim())) }

interface RoleCatalogueItem { roleCode: string; description: string; financialAuthority: boolean; applicableScopes: string[]; permissions: string[] }
interface UserAccessResponse {
  userId: number; employeeId: number; employeeCode: string; employeeName: string; designation: string; officialEmail: string | null; accountStatus: string
  failedLoginAttempts: number; lockedAt: string | null
  roles: Array<{ assignmentId: number; roleCode: string; description: string; scopeType: string; scopeValue: number | null }>
  effectivePermissions: string[]
  activeSession: { ipAddress: string | null; userAgent: string | null; issuedAt: string; lastActivityAt: string; expiresAt: string } | null
}
interface AdminPasswordResetResponse { status: 'RESET_EMAIL_SENT'; message: string }

function canResetPassword(employee: EmployeeOnboardingSummary, currentUserId: number | null, permitted: boolean): boolean {
  return permitted && employee.userId !== null && employee.userId !== currentUserId && employee.accountStatus === 'ACTIVE'
}

function ResetPasswordDialog({ employee, pending, failed, onClose, onConfirm }: { employee: EmployeeOnboardingSummary; pending: boolean; failed: boolean; onClose: () => void; onConfirm: () => void }) {
  return <Modal title="Reset Password" onClose={onClose}><dl className="grid grid-cols-2 gap-2 text-sm"><dt className="text-slate-500">Employee Name</dt><dd>{employee.employeeName}</dd><dt className="text-slate-500">Employee Code</dt><dd>{employee.employeeCode}</dd><dt className="text-slate-500">Designation</dt><dd>{employee.designation}</dd><dt className="text-slate-500">Account Email</dt><dd>{onboardingEmail(employee)}</dd></dl><p className="mt-5 text-sm text-slate-600">Password reset instructions will be sent to the employee's account email address.</p><p className="mt-2 text-sm text-slate-600">You will not see or set the employee's password. The employee will choose a new password using a secure, time-limited reset link.</p>{failed && <p className="mt-3 text-sm text-red-700">Password reset email could not be delivered.</p>}<div className="mt-5 flex justify-end gap-2"><button onClick={onClose} disabled={pending} className="rounded border px-3 py-2 text-sm">Cancel</button><button onClick={onConfirm} disabled={pending} className="rounded bg-brand-forest px-3 py-2 text-sm font-medium text-white disabled:opacity-50">{pending ? 'Sending…' : 'Send Reset Email'}</button></div></Modal>
}

/** USER_UNLOCK admin action (V248) - reason is mandatory so every unlock is self-documenting in the audit trail (ACCOUNT_UNLOCKED). Unlocking also sends the employee a confirmation email. */
function UnlockAccountDialog({ employee, pending, failed, onClose, onConfirm }: { employee: EmployeeOnboardingSummary; pending: boolean; failed: boolean; onClose: () => void; onConfirm: (reason: string) => void }) {
  const [reason, setReason] = useState('')
  return <Modal title="Unlock Account" onClose={onClose}>
    <dl className="grid grid-cols-2 gap-2 text-sm"><dt className="text-slate-500">Employee Name</dt><dd>{employee.employeeName}</dd><dt className="text-slate-500">Employee Code</dt><dd>{employee.employeeCode}</dd><dt className="text-slate-500">Designation</dt><dd>{employee.designation}</dd><dt className="text-slate-500">Official Email</dt><dd>{employee.officialEmail}</dd></dl>
    <p className="mt-5 text-sm text-slate-600">This account was locked after repeated unsuccessful sign-in attempts. Unlocking restores login access immediately and sends the employee a confirmation email.</p>
    <label className="mt-4 block text-sm font-medium text-slate-700">
      Reason for unlocking <span className="text-red-600">*</span>
      <textarea value={reason} onChange={(e) => setReason(e.target.value)} rows={3} placeholder="e.g. Employee verified identity over phone and confirmed this was them" className="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
    </label>
    {failed && <p className="mt-3 text-sm text-red-700">The account could not be unlocked. Please try again.</p>}
    <div className="mt-5 flex justify-end gap-2">
      <button onClick={onClose} disabled={pending} className="rounded border px-3 py-2 text-sm">Cancel</button>
      <button onClick={() => onConfirm(reason.trim())} disabled={pending || !reason.trim()} className="rounded bg-brand-forest px-3 py-2 text-sm font-medium text-white disabled:opacity-50">{pending ? 'Unlocking…' : 'Unlock Account'}</button>
    </div>
  </Modal>
}

function InitialRolesPicker({ catalogue, loading, selections, onChange }: { catalogue: RoleCatalogueItem[]; loading: boolean; selections: Array<{ roleCode: string; scopeType: string }>; onChange: (next: Array<{ roleCode: string; scopeType: string }>) => void }) {
  const available = catalogue.filter((role) => role.roleCode !== 'USER' && !selections.some((selection) => selection.roleCode === role.roleCode))
  const add = () => { const role = available[0]; if (role) onChange([...selections, { roleCode: role.roleCode, scopeType: role.applicableScopes[0] ?? '' }]) }
  return <section className="mt-5"><p className="text-xs font-semibold uppercase text-slate-500">Additional Roles</p><p className="mt-1 text-sm text-slate-600">Optional roles are assigned with the invitation and are preserved when the employee activates their account.</p>{loading && <p className="mt-2 text-sm text-slate-500">Loading available roles…</p>}{selections.map((selection, index) => { const role = catalogue.find((item) => item.roleCode === selection.roleCode); return <div key={selection.roleCode} className="mt-3 rounded border border-slate-200 p-3"><div className="flex items-start justify-between gap-3"><div><p className="font-medium text-slate-800">{role?.roleCode.replace(/_/g, ' ')}</p><p className="text-sm text-slate-600">{role?.description}</p>{role?.financialAuthority && <p className="mt-2 rounded bg-amber-50 p-2 text-xs text-amber-800">Financial Authority — confirm that this access has been properly authorized.</p>}</div><button onClick={() => onChange(selections.filter((_, itemIndex) => itemIndex !== index))} className="text-sm text-red-700">Remove</button></div><label className="mt-3 block text-sm text-slate-600">Scope<select value={selection.scopeType} onChange={(event) => onChange(selections.map((item, itemIndex) => itemIndex === index ? { ...item, scopeType: event.target.value } : item))} className="mt-1 block w-full rounded border px-2 py-2 text-sm">{role?.applicableScopes.map((scope) => <option key={scope} value={scope}>{scope}</option>)}</select></label></div> })}{available.length > 0 && <button onClick={add} className="mt-3 rounded border border-brand-forest px-3 py-2 text-sm font-medium text-brand-forest">Add additional role</button>}</section>
}

function AccessDialog({ data, loading, failed, onClose }: { data?: UserAccessResponse; loading: boolean; failed: boolean; onClose: () => void }) {
  return <Modal title="Access Overview" onClose={onClose}>{loading && <LoadingState />}{failed && <p className="text-sm text-red-700">Access details could not be loaded. You may not have permission to view this account.</p>}{data && <><section><p className="text-xs font-semibold uppercase text-slate-500">Employee</p><p className="mt-1 font-semibold text-slate-800">{data.employeeName} <span className="font-normal text-slate-500">({data.employeeCode})</span></p><p className="text-sm text-slate-600">{data.designation} · {data.officialEmail ?? 'No official email'} · {data.accountStatus.replace(/_/g, ' ')}</p></section><AccountSecuritySection data={data} /><section className="mt-5"><p className="text-xs font-semibold uppercase text-slate-500">Assigned Roles</p><div className="mt-2 space-y-2">{data.roles.length ? data.roles.map((role) => <div key={role.assignmentId} className="rounded border border-slate-200 p-3"><p className="font-medium">{role.roleCode.replace(/_/g, ' ')}</p><p className="text-sm text-slate-600">{role.description}</p><p className="text-xs text-slate-500">Scope: {role.scopeValue === null ? role.scopeType : `${role.scopeType} (${role.scopeValue})`}</p></div>) : <p className="text-sm text-slate-500">No active role assignments.</p>}</div></section><section className="mt-5"><p className="text-xs font-semibold uppercase text-slate-500">Effective Access</p><p className="mt-1 text-sm text-slate-600">Permissions are calculated by HRMS from active role assignments.</p><details className="mt-2 rounded border border-slate-200 p-3"><summary className="cursor-pointer text-sm font-medium">Technical Details ({data.effectivePermissions.length})</summary><div className="mt-2 flex flex-wrap gap-2">{data.effectivePermissions.length ? data.effectivePermissions.map((permission) => <span key={permission} className="rounded bg-slate-100 px-2 py-1 text-xs">{permission}</span>) : <span className="text-sm text-slate-500">No effective permissions.</span>}</div></details></section></>}</Modal>
}

/** Account-security summary (V248: failed-attempt count, lock timestamp, active-session metadata) - shown to HR/System Admin only, inside the existing Access Overview dialog. */
function AccountSecuritySection({ data }: { data: UserAccessResponse }) {
  return <section className="mt-5 rounded-md bg-slate-50 p-4">
    <p className="text-xs font-semibold uppercase text-slate-500">Account Security</p>
    <dl className="mt-2 grid grid-cols-2 gap-1 text-sm">
      <dt className="text-slate-500">Failed login attempts</dt><dd>{data.failedLoginAttempts}</dd>
      {data.lockedAt && <><dt className="text-slate-500">Locked at</dt><dd className="text-red-700">{new Date(data.lockedAt).toLocaleString()}</dd></>}
    </dl>
    <p className="mt-3 text-xs font-semibold uppercase text-slate-500">Active Session</p>
    {data.activeSession ? (
      <dl className="mt-1 grid grid-cols-2 gap-1 text-sm">
        <dt className="text-slate-500">IP address</dt><dd>{data.activeSession.ipAddress ?? 'Unknown'}</dd>
        <dt className="text-slate-500">Device / browser</dt><dd className="truncate" title={data.activeSession.userAgent ?? undefined}>{data.activeSession.userAgent ?? 'Unknown'}</dd>
        <dt className="text-slate-500">Signed in since</dt><dd>{new Date(data.activeSession.issuedAt).toLocaleString()}</dd>
        <dt className="text-slate-500">Last activity</dt><dd>{new Date(data.activeSession.lastActivityAt).toLocaleString()}</dd>
      </dl>
    ) : <p className="mt-1 text-sm text-slate-500">No active session.</p>}
  </section>
}

function RoleReferenceDialog({ data, loading, failed, onClose }: { data?: RoleCatalogueItem[]; loading: boolean; failed: boolean; onClose: () => void }) {
  return <Modal title="Role & Access Reference" onClose={onClose}>{loading && <LoadingState />}{failed && <p className="text-sm text-red-700">The role reference could not be loaded.</p>}{data && <div className="space-y-3">{data.map((role) => <details key={role.roleCode} className="rounded border border-slate-200 p-3"><summary className="cursor-pointer font-medium text-slate-800">{role.roleCode.replace(/_/g, ' ')} {role.financialAuthority && <span className="ml-2 rounded bg-amber-100 px-2 py-1 text-xs text-amber-800">Financial Authority</span>}</summary><p className="mt-2 text-sm text-slate-600">{role.description}</p><p className="mt-2 text-xs text-slate-500">Applicable scopes: {role.applicableScopes.join(', ')}</p><details className="mt-2"><summary className="cursor-pointer text-sm text-brand-forest">Technical Details ({role.permissions.length} permissions)</summary><div className="mt-2 flex flex-wrap gap-2">{role.permissions.map((permission) => <span key={permission} className="rounded bg-slate-100 px-2 py-1 text-xs">{permission}</span>)}</div></details></details>)}</div>}</Modal>
}

function ManageRolesDialog({ data, loading, failed, catalogue, mutationFailed, onClose, onAssign, onRevoke }: { data?: UserAccessResponse; loading: boolean; failed: boolean; catalogue: RoleCatalogueItem[]; mutationFailed: boolean; onClose: () => void; onAssign: (roleCode: string, scopeType: string) => void; onRevoke: (assignmentId: number) => void }) {
  const [roleCode, setRoleCode] = useState('')
  const [scope, setScope] = useState('')
  const role = catalogue.find((item) => item.roleCode === roleCode)
  const assigned = new Set(data?.roles.map((item) => item.roleCode) ?? [])
  const available = catalogue.filter((item) => !assigned.has(item.roleCode))
  return <Modal title="Manage Roles" onClose={onClose}>{loading && <LoadingState />}{failed && <p className="text-sm text-red-700">Role management data could not be loaded.</p>}{data && <><p className="font-semibold text-slate-800">{data.employeeName} <span className="font-normal text-slate-500">({data.employeeCode})</span></p><p className="mt-1 text-sm text-slate-600">{data.designation} · {data.officialEmail ?? 'No official email'} · {data.accountStatus.replace(/_/g, ' ')}</p><section className="mt-5"><p className="text-xs font-semibold uppercase text-slate-500">Current access</p>{data.roles.map((assignment) => <div key={assignment.assignmentId} className="mt-2 flex items-center justify-between rounded border border-slate-200 p-3"><div><p className="font-medium text-sm">{assignment.roleCode}</p><p className="text-xs text-slate-500">{assignment.description} · {assignment.scopeType}</p></div><button onClick={() => { if (window.confirm(`Remove ${assignment.roleCode} (${assignment.scopeType}) from ${data.employeeName}?`)) onRevoke(assignment.assignmentId) }} className="text-sm font-medium text-red-700">Remove</button></div>)}</section><section className="mt-5 border-t pt-4"><p className="text-xs font-semibold uppercase text-slate-500">Available roles</p><p className="mt-1 text-sm text-slate-600">Scope changes are not offered because HRMS has no direct scope-update operation.</p>{available.length ? <div className="mt-3 flex flex-wrap gap-2"><select value={roleCode} onChange={(event) => { setRoleCode(event.target.value); setScope('') }} className="rounded border px-2 py-2 text-sm"><option value="">Select role</option>{available.map((item) => <option value={item.roleCode} key={item.roleCode}>{item.roleCode} — {item.description}</option>)}</select><select value={scope} onChange={(event) => setScope(event.target.value)} disabled={!roleCode} className="rounded border px-2 py-2 text-sm"><option value="">Select scope</option>{role?.applicableScopes.map((item) => <option value={item} key={item}>{item}</option>)}</select><button disabled={!roleCode || !scope} onClick={() => { const warning = role?.financialAuthority ? 'This role grants financial authority. Confirm that the assignment has been properly authorized.\n\n' : ''; if (window.confirm(`${warning}Assign ${roleCode} with ${scope} scope?`)) onAssign(roleCode, scope) }} className="rounded bg-brand-forest px-3 py-2 text-sm font-medium text-white disabled:opacity-50">Add role</button></div> : <p className="mt-2 text-sm text-slate-500">No additional roles are available.</p>}</section>{mutationFailed && <p className="mt-3 text-sm text-red-700">The role change was not accepted. The account may be protected or the request may no longer be valid.</p>}</>}</Modal>
}

function Modal({ title, onClose, children }: { title: string; onClose: () => void; children: React.ReactNode }) { return <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/40 p-4"><div className="max-h-[90vh] w-full max-w-2xl overflow-y-auto rounded-lg bg-white p-6 shadow-xl"><div className="mb-4 flex justify-between gap-4"><h2 className="text-lg font-semibold text-slate-800">{title}</h2><button onClick={onClose} className="text-sm text-slate-500">Close</button></div>{children}</div></div> }

function onboardingEmail(employee: EmployeeOnboardingSummary): string | null {
  if (supportsOfficialAccess(employee)) return employee.officialEmail
  const personal = employee.personalEmail?.trim() ?? ''
  return /^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(personal) && !['jci.gov.in', 'jcimail.in'].includes(personal.split('@')[1].toLowerCase()) ? personal : null
}
