import { CombinedLeaveBreakdown } from '../../components/leave/CombinedLeaveBreakdown'
import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { formatDate } from '../../lib/date'
import { formatEmployeeName } from '../../lib/employeeName'
import { LeaveApplicationForm } from '../../components/leave/LeaveApplicationForm'
import { CombinedLeaveApplicationForm } from '../../components/leave/CombinedLeaveApplicationForm'
import { RhDraftApplication } from '../../components/leave/RhDraftApplication'
import { StandaloneRhApplicationForm } from '../../components/leave/StandaloneRhApplicationForm'
import { StationLeaveForm } from '../../components/leave/StationLeaveForm'
import { LeaveRecordCard } from '../../components/leave/LeaveRecordCard'
import { LeaveBalanceSplitCard } from '../../components/leave/LeaveBalanceSplitCard'
import { LeaveRoutingModal } from '../../components/leave/LeaveRoutingModal'
import { MyApplications } from '../../components/leave/MyApplications'
import { LeavePolicyPanel } from '../../components/leave/LeavePolicyPanel'
import { LeaveConversionPanel } from '../../components/leave/LeaveConversion'
import { LinkOfficerAssignmentsCard } from '../../components/leave/LinkOfficerAssignmentsCard'
import { LeaveOverviewCard } from '../../components/leave/LeaveOverviewCard'
import { ElLedgerModal } from '../../components/leave/ElLedgerModal'
import { Badge, Card, ErrorState, LoadingState, PageHeader, SecondaryButton } from '../../components/common/ui'
import type { EmployeeResponse, LeaveApplicationResponse } from '../../types/api'

type ApplicationMode = 'standard' | 'rh' | 'combined' | 'station'

const STATUS_TONE: Record<string, 'neutral' | 'success' | 'warning' | 'danger'> = {
  DRAFT: 'neutral',
  PENDING_APPROVAL: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
  CANCELLED: 'neutral',
}

/** Employee leave workspace with self-scoped history and resumable saved drafts. */
export function LeavePage() {
  const { employeeId: tokenEmployeeId, me } = useAuth()
  const employeeId = me?.employeeId ?? tokenEmployeeId
  const queryClient = useQueryClient()
  const [applicationMode, setApplicationMode] = useState<ApplicationMode>('standard')
  const [routingModalId, setRoutingModalId] = useState<number | null>(null)
  const [accountOpen, setAccountOpen] = useState(false)
  const today = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Kolkata' }).format(new Date())

  const profile = useQuery({
    queryKey: ['employee', employeeId],
    queryFn: async () => (await apiClient.get<EmployeeResponse>(`/employees/${employeeId}`)).data,
    enabled: employeeId !== null,
  })

  // ---- look up an existing application ----
  const [lookupId, setLookupId] = useState('')
  const [activeId, setActiveId] = useState<number | null>(null)

  const lookup = useQuery({
    queryKey: ['leave-application', activeId],
    queryFn: async () => (await apiClient.get<LeaveApplicationResponse>(`/leave-applications/${activeId}`)).data,
    enabled: activeId !== null,
  })

  const cancelMutation = useMutation({
    mutationFn: async (id: number) => (await apiClient.post<LeaveApplicationResponse>(`/leave-applications/${id}/cancel`)).data,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['leave-application', activeId] })
      queryClient.invalidateQueries({ queryKey: ['leave-balances-mine'] })
    },
  })

  function onLookedUpDraftSaved() {
    queryClient.invalidateQueries({ queryKey: ['leave-application', activeId] })
  }

  function onNewApplicationSaved(saved: LeaveApplicationResponse) {
    setLookupId(String(saved.id))
    setActiveId(saved.id)
    queryClient.setQueryData(['leave-application', saved.id], saved)
    queryClient.invalidateQueries({ queryKey: ['ess-my-applications'] })
  }

  return (
    <div>
      <PageHeader title="Leave Management" description="Apply for leave, track applications, and see your leave balances" />
      <LinkOfficerAssignmentsCard />
      {employeeId !== null && <div className="mb-6"><LeaveOverviewCard onOpenAccount={() => setAccountOpen(true)} /></div>}

      {profile.data && (
        <Card className="mb-6">
          <div className="grid grid-cols-2 gap-3 text-sm sm:grid-cols-4">
            <div>
              <p className="text-xs text-slate-400">Employee ID</p>
              <p className="font-medium text-slate-700">{profile.data.employeeCode}</p>
            </div>
            <div>
              <p className="text-xs text-slate-400">Name</p>
              <p className="font-medium text-slate-700">
                {formatEmployeeName(profile.data.firstName, null, profile.data.lastName)}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-400">Designation</p>
              <p className="font-medium text-slate-700">{profile.data.designationTitle}</p>
            </div>
            <div>
              <p className="text-xs text-slate-400">Department</p>
              <p className="font-medium text-slate-700">{profile.data.departmentName}</p>
            </div>
          </div>
        </Card>
      )}

      {employeeId !== null && (
        <div className="mb-6">
          <LeaveBalanceSplitCard year={new Date().getFullYear()} />
        </div>
      )}

      <div className="mb-4 flex gap-2">
        {(['standard', 'rh', 'combined', 'station'] as ApplicationMode[]).map((m) => (
          <button
            key={m}
            type="button"
            onClick={() => setApplicationMode(m)}
            className={`rounded-full px-3 py-1.5 text-xs font-medium transition-colors ${
              applicationMode === m ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600'
            }`}
          >
            {m === 'standard' ? 'Standard Leave' : m === 'rh' ? 'Restricted Holiday' : m === 'combined' ? 'Combined CL + RH' : 'Station Leave'}
          </button>
        ))}
      </div>

      <div className="grid gap-6 lg:grid-cols-2">
        {employeeId === null ? (
          <Card>
            <LoadingState label="Resolving your employee record..." />
          </Card>
        ) : applicationMode === 'standard' ? (
          <LeaveApplicationForm key="create" mode="create" employeeId={employeeId} onSaved={onNewApplicationSaved} />
        ) : applicationMode === 'rh' ? (
          <StandaloneRhApplicationForm key="standalone-rh" onSaved={onNewApplicationSaved} />
        ) : applicationMode === 'station' ? (
          <StationLeaveForm key="station-leave" />
        ) : (
          <CombinedLeaveApplicationForm
            key="combined"
            onSaved={() => queryClient.invalidateQueries({ queryKey: ['leave-balances-mine'] })}
          />
        )}

        <div className="space-y-6">
          <Card>
            <h2 className="mb-3 text-sm font-semibold text-slate-700">Look Up Application</h2>
            <form
              className="flex gap-2"
              onSubmit={(e) => {
                e.preventDefault()
                const parsed = Number(lookupId)
                if (!Number.isNaN(parsed) && parsed > 0) setActiveId(parsed)
              }}
            >
              <input
                value={lookupId}
                onChange={(e) => setLookupId(e.target.value)}
                className="flex-1 rounded-md border border-slate-300 px-3 py-2 text-sm"
                placeholder="Application ID"
              />
              <SecondaryButton type="submit">Load</SecondaryButton>
            </form>

            {lookup.isLoading && (
              <div className="mt-4">
                <LoadingState />
              </div>
            )}
            {lookup.isError && (
              <div className="mt-4">
                <ErrorState message="Could not load that application." />
              </div>
            )}
          </Card>

          {lookup.data?.status === 'DRAFT' && lookup.data.leaveTypeCode === 'RH' && (
            <RhDraftApplication application={lookup.data} onSaved={onNewApplicationSaved} />
          )}

          {lookup.data && lookup.data.status === 'DRAFT' && lookup.data.leaveTypeCode !== 'RH' && employeeId !== null && (
            <LeaveApplicationForm
              key={`edit-${lookup.data.id}`}
              mode="edit"
              employeeId={employeeId}
              application={lookup.data}
              onSaved={onLookedUpDraftSaved}
            />
          )}

          {lookup.data && (
            <LeavePolicyPanel key={`policy-${lookup.data.id}-${lookup.data.status}`} application={lookup.data} mode="self" />
          )}

          {lookup.data && employeeId !== null && lookup.data.status === 'APPROVED' && lookup.data.startDate <= today && lookup.data.endDate >= today && (
            <LeaveConversionPanel key={`conv-${lookup.data.id}-${lookup.data.status}`} application={lookup.data} employeeId={employeeId} />
          )}

          {lookup.data && lookup.data.status !== 'DRAFT' && (
            <Card>
              <div className="space-y-3">
                  {lookup.data && <CombinedLeaveBreakdown application={lookup.data} />}
                <div className="flex items-center justify-between">
                  <p className="font-medium text-slate-700">
                    {lookup.data.leaveTypeCode}
                    {lookup.data.leaveSession !== 'FULL_DAY' && ` (${lookup.data.leaveSession === 'FIRST_HALF' ? '1st Half' : '2nd Half'})`}
                    {' · '}
                    {formatDate(lookup.data.startDate)} to {formatDate(lookup.data.endDate)}
                  </p>
                  <Badge tone={STATUS_TONE[lookup.data.status] ?? 'neutral'}>{lookup.data.status.replace(/_/g, ' ')}</Badge>
                </div>
                <p className="text-sm text-slate-500">{lookup.data.reason}</p>
                <div className="flex gap-2">
                  <SecondaryButton onClick={() => setRoutingModalId(lookup.data!.id)}>View Routing</SecondaryButton>
                  {lookup.data.status === 'PENDING_APPROVAL' || (lookup.data.status === 'APPROVED' && lookup.data.startDate > today) ? (
                    <SecondaryButton onClick={() => cancelMutation.mutate(lookup.data!.id)} disabled={cancelMutation.isPending}>
                      Withdraw leave
                    </SecondaryButton>
                  ) : null}
                  {lookup.data.status === 'APPROVED' && lookup.data.startDate <= today && lookup.data.endDate >= today && (
                    <span className="text-xs text-slate-500">Conversion is available above. Leave extension requires the dedicated extension workflow, which is not yet configured.</span>
                  )}
                </div>
              </div>
            </Card>
          )}
        </div>
      </div>

      <LeaveRecordCard />

      <div className="mt-6"><MyApplications onOpen={(id) => { setActiveId(id); setLookupId(String(id)); window.scrollTo({ top: 0, behavior: 'smooth' }) }} /></div>

      {routingModalId !== null && <LeaveRoutingModal applicationId={routingModalId} onClose={() => setRoutingModalId(null)} />}
      {accountOpen && employeeId !== null && <ElLedgerModal self employeeId={employeeId} employeeLabel={profile.data ? `${profile.data.employeeCode} · ${formatEmployeeName(profile.data.firstName, null, profile.data.lastName)}` : 'me'} onClose={() => setAccountOpen(false)} />}
    </div>
  )
}
