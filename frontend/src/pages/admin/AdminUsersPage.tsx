import { useEffect, useState } from 'react'
import axios from 'axios'
import { Loader2, RefreshCw, ShieldAlert, UserPlus } from 'lucide-react'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'

interface AdminUserSummary {
  userId: number
  employeeId: number
  employeeCode: string
  name: string
  username: string
  status: string
  hasPasswordCredential: boolean
  roles: string[]
}

const ROLE_CODES = [
  'SYSTEM_ADMIN', 'USER', 'HR_ADMIN', 'HR_ADMIN_PERS', 'HR_MAKER_PERS', 'HR_ADMIN_BILL', 'HR_MAKER_BILL',
  'HR_ADMIN_EST', 'HR_MAKER_EST', 'FIN_ADMIN', 'FIN_ADMIN_CPF', 'FIN_MAKER_CPF', 'FIN_ADMIN_DISB',
  'FIN_MAKER_DISB', 'JCIECCS_ADMIN', 'JCIECCS_MAKER', 'IT_ADMIN_STORE', 'IT_MAKER_STORE',
]
const SCOPE_TYPES = ['SELF', 'OFFICE', 'REGION', 'HO', 'ALL_JCI']

/**
 * /admin/users - SYSTEM_ADMIN user administration (USER_VIEW/USER_PROVISION/USER_INVITE/
 * USER_ROLE_ASSIGN, all permission-gated - see ProtectedRoute's `permissions` prop in App.tsx).
 * Resend/revoke-invitation actions are NOT built here yet - there is no "list pending
 * invitations" backend endpoint to drive that UI from (AdminOnboardingController only exposes
 * invite/resend/revoke by invitation id, which this page has no way to discover); flagged as a
 * follow-up rather than built against fabricated data.
 */
export function AdminUsersPage() {
  const { hasPermission } = useAuth()
  const [users, setUsers] = useState<AdminUserSummary[] | null>(null)
  const [loadError, setLoadError] = useState<string | null>(null)
  const [inviteEmployeeId, setInviteEmployeeId] = useState('')
  const [inviteBusy, setInviteBusy] = useState(false)
  const [inviteMessage, setInviteMessage] = useState<string | null>(null)
  const [roleForm, setRoleForm] = useState<{ userId: number; roleCode: string; scopeType: string } | null>(null)
  const [roleBusy, setRoleBusy] = useState(false)

  function load() {
    setLoadError(null)
    apiClient
      .get<AdminUserSummary[]>('/admin/users')
      .then((response) => setUsers(response.data))
      .catch(() => setLoadError('Could not load users.'))
  }

  useEffect(() => {
    if (hasPermission('USER_VIEW')) load()
  }, [hasPermission])

  async function handleInvite(e: React.FormEvent) {
    e.preventDefault()
    const employeeId = Number(inviteEmployeeId)
    if (!Number.isInteger(employeeId) || employeeId <= 0) return
    setInviteBusy(true)
    setInviteMessage(null)
    try {
      await apiClient.post(`/admin/onboarding/invite/${employeeId}`)
      setInviteMessage(`Invitation sent for employee ${employeeId}.`)
      setInviteEmployeeId('')
      load()
    } catch (err) {
      if (axios.isAxiosError<{ message?: string }>(err) && err.response?.data?.message) {
        setInviteMessage(err.response.data.message)
      } else {
        setInviteMessage('Could not send invitation.')
      }
    } finally {
      setInviteBusy(false)
    }
  }

  async function handleAssignRole(e: React.FormEvent) {
    e.preventDefault()
    if (!roleForm) return
    setRoleBusy(true)
    try {
      await apiClient.post('/admin/users/roles', {
        userId: roleForm.userId,
        roleCode: roleForm.roleCode,
        scopeType: roleForm.scopeType,
      })
      setRoleForm(null)
      load()
    } catch {
      // Inline row action - the table's own state (unchanged role list) is the failure signal here.
    } finally {
      setRoleBusy(false)
    }
  }

  if (!hasPermission('USER_VIEW')) {
    return (
      <div className="flex flex-col items-center justify-center gap-2 p-8 text-center text-slate-500">
        <ShieldAlert size={28} />
        <p>You don't have permission to view user administration.</p>
      </div>
    )
  }

  return (
    <div className="p-6">
      <div className="mb-6 flex items-center justify-between">
        <h1 className="text-xl font-semibold text-brand-forest">User Administration</h1>
        <button onClick={load} className="flex items-center gap-1.5 rounded-md border border-slate-300 px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-50">
          <RefreshCw size={14} /> Refresh
        </button>
      </div>

      {hasPermission('USER_PROVISION', 'USER_INVITE') && (
        <form onSubmit={handleInvite} className="mb-6 flex items-end gap-2 rounded-lg border border-slate-200 bg-slate-50 p-4">
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Employee ID to invite</label>
            <input
              value={inviteEmployeeId}
              onChange={(e) => setInviteEmployeeId(e.target.value)}
              className="w-40 rounded-md border border-slate-300 px-2 py-1.5 text-sm"
              placeholder="e.g. 42"
            />
          </div>
          <button
            type="submit"
            disabled={inviteBusy}
            className="flex items-center gap-1.5 rounded-md bg-brand-forest px-3 py-1.5 text-sm font-medium text-white hover:bg-brand-forest-dark disabled:opacity-60"
          >
            {inviteBusy ? <Loader2 size={14} className="animate-spin" /> : <UserPlus size={14} />}
            Send Invitation
          </button>
          {inviteMessage && <span className="pb-1.5 text-xs text-slate-600">{inviteMessage}</span>}
        </form>
      )}

      {loadError && <p className="text-sm text-red-600">{loadError}</p>}

      {users && (
        <div className="overflow-x-auto rounded-lg border border-slate-200">
          <table className="w-full text-left text-sm">
            <thead className="bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-4 py-2">Employee</th>
                <th className="px-4 py-2">Email</th>
                <th className="px-4 py-2">Status</th>
                <th className="px-4 py-2">Password Set</th>
                <th className="px-4 py-2">Roles</th>
                {hasPermission('USER_ROLE_ASSIGN') && <th className="px-4 py-2">Assign Role</th>}
              </tr>
            </thead>
            <tbody>
              {users.map((u) => (
                <tr key={u.userId} className="border-t border-slate-100">
                  <td className="px-4 py-2">{u.employeeCode} - {u.name}</td>
                  <td className="px-4 py-2">{u.username}</td>
                  <td className="px-4 py-2">{u.status}</td>
                  <td className="px-4 py-2">{u.hasPasswordCredential ? 'Yes' : 'No'}</td>
                  <td className="px-4 py-2">{u.roles.join(', ') || '—'}</td>
                  {hasPermission('USER_ROLE_ASSIGN') && (
                    <td className="px-4 py-2">
                      {roleForm?.userId === u.userId ? (
                        <form onSubmit={handleAssignRole} className="flex items-center gap-1">
                          <select
                            value={roleForm.roleCode}
                            onChange={(e) => setRoleForm({ ...roleForm, roleCode: e.target.value })}
                            className="rounded border border-slate-300 px-1 py-1 text-xs"
                          >
                            {ROLE_CODES.map((r) => <option key={r} value={r}>{r}</option>)}
                          </select>
                          <select
                            value={roleForm.scopeType}
                            onChange={(e) => setRoleForm({ ...roleForm, scopeType: e.target.value })}
                            className="rounded border border-slate-300 px-1 py-1 text-xs"
                          >
                            {SCOPE_TYPES.map((s) => <option key={s} value={s}>{s}</option>)}
                          </select>
                          <button type="submit" disabled={roleBusy} className="rounded bg-brand-forest px-2 py-1 text-xs text-white disabled:opacity-60">
                            Assign
                          </button>
                          <button type="button" onClick={() => setRoleForm(null)} className="text-xs text-slate-400">
                            Cancel
                          </button>
                        </form>
                      ) : (
                        <button
                          onClick={() => setRoleForm({ userId: u.userId, roleCode: ROLE_CODES[0], scopeType: SCOPE_TYPES[0] })}
                          className="text-xs font-medium text-brand-forest hover:underline"
                        >
                          + Assign role
                        </button>
                      )}
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}
