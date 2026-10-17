import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { formatDate } from '../../lib/date'
import { Badge, Card, ErrorState, LoadingState, PageHeader, SecondaryButton } from '../../components/common/ui'
import { PersonalParticularsChangeRequestModal } from './PersonalParticularsChangeRequestModal'
import type {
  EmployeeResponse,
  PersonalParticularType,
  PersonalParticularsChangeRequestResponse,
  PersonalParticularsChangeRequestStatus,
  SocialProfileResponse,
} from '../../types/api'

const PARTICULAR_LABELS: Record<PersonalParticularType, string> = {
  EWS: 'Economically Weaker Section (EWS)',
  EX_SERVICEMEN: 'Ex-Servicemen',
  DISABILITY_PARTICULARS: 'Disability Particulars',
  RELIGION: 'Religion',
  MOTHER_LANGUAGE: 'Mother Language',
}

const STATUS_TONE: Record<PersonalParticularsChangeRequestStatus, 'neutral' | 'success' | 'danger' | 'warning'> = {
  PENDING: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
  WITHDRAWN: 'neutral',
}

const BAND_LABELS: Record<string, string> = {
  PCT_40_49: '40% - 49%',
  PCT_50_59: '50% - 59%',
  PCT_60_69: '60% - 69%',
  PCT_70_79: '70% - 79%',
  PCT_80_PLUS: '80% and above',
}

/**
 * EWS / Ex-Servicemen / Disability Particulars self-service (PIMS
 * Personal Particulars Phase 2). Read-only display of the authoritative
 * record plus "Request Correction" (RESTRICTED_CHANGE_REQUEST, not direct
 * edit - Spec Section 79-80/91/95) - mirrors how CPF Transaction Disputes'
 * ESS page shows the passbook read-only with a raise-dispute action per row.
 */
export function PersonalParticularsPage() {
  const { employeeId } = useAuth()
  const queryClient = useQueryClient()
  const [requestModalType, setRequestModalType] = useState<PersonalParticularType | null>(null)

  const socialProfileQuery = useQuery({
    queryKey: ['employee-social-profile', employeeId],
    queryFn: async () => {
      const res = await apiClient.get<SocialProfileResponse>(`/employees/${employeeId}/social-profile`, {
        validateStatus: (s) => s === 200 || s === 204,
      })
      return res.status === 200 ? res.data : null
    },
    enabled: employeeId !== null,
  })

  // Religion/Mother Language live on Employee itself, not EmployeeSocialProfile (V128).
  const employeeQuery = useQuery({
    queryKey: ['employee', employeeId],
    queryFn: async () => (await apiClient.get<EmployeeResponse>(`/employees/${employeeId}`)).data,
    enabled: employeeId !== null,
  })

  const myRequestsQuery = useQuery({
    queryKey: ['my-personal-particulars-change-requests'],
    queryFn: async () => (await apiClient.get<PersonalParticularsChangeRequestResponse[]>('/v1/ess/personal-particulars/change-requests')).data,
  })

  const withdrawMutation = useMutation({
    mutationFn: async (id: number) => apiClient.post(`/v1/ess/personal-particulars/change-requests/${id}/withdraw`),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['my-personal-particulars-change-requests'] }),
  })

  const pendingByType = new Map<PersonalParticularType, PersonalParticularsChangeRequestResponse>()
  for (const request of myRequestsQuery.data ?? []) {
    if (request.status === 'PENDING') pendingByType.set(request.particularType, request)
  }

  const profile = socialProfileQuery.data
  const employee = employeeQuery.data
  const disabilityBand = profile?.disabilityPercentageBand ? BAND_LABELS[profile.disabilityPercentageBand] : null

  return (
    <div className="space-y-6">
      <PageHeader title="Personal Details - Religion, Mother Language, EWS, Ex-Servicemen & Disability" />

      {socialProfileQuery.isLoading || employeeQuery.isLoading ? (
        <LoadingState label="Loading..." />
      ) : socialProfileQuery.isError || employeeQuery.isError ? (
        <ErrorState message="Could not load your personal particulars." />
      ) : (
        <Card>
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
            <ParticularRow
              label={PARTICULAR_LABELS.RELIGION}
              currentDisplay={
                [employee?.religionLabel ?? 'Not recorded', employee?.nationalMinorityClassification ? `(${employee.nationalMinorityClassification.replaceAll('_', ' ')})` : null]
                  .filter(Boolean)
                  .join(' - ')
              }
              pending={pendingByType.get('RELIGION')}
              onRequestCorrection={() => setRequestModalType('RELIGION')}
            />
            <ParticularRow
              label={PARTICULAR_LABELS.MOTHER_LANGUAGE}
              currentDisplay={employee?.motherLanguageLabel ?? 'Not recorded'}
              pending={pendingByType.get('MOTHER_LANGUAGE')}
              onRequestCorrection={() => setRequestModalType('MOTHER_LANGUAGE')}
            />
            <ParticularRow
              label={PARTICULAR_LABELS.EWS}
              currentDisplay={profile?.isEws ? 'Yes' : 'No'}
              pending={pendingByType.get('EWS')}
              onRequestCorrection={() => setRequestModalType('EWS')}
            />
            <ParticularRow
              label={PARTICULAR_LABELS.EX_SERVICEMEN}
              currentDisplay={profile?.isExServiceman ? 'Yes' : 'No'}
              pending={pendingByType.get('EX_SERVICEMEN')}
              onRequestCorrection={() => setRequestModalType('EX_SERVICEMEN')}
            />
            <ParticularRow
              label={PARTICULAR_LABELS.DISABILITY_PARTICULARS}
              currentDisplay={
                profile?.isPwbd
                  ? [profile.disabilityTypeLabel ?? 'Type not recorded', profile.disabilityPercentage != null ? `${profile.disabilityPercentage}%` : null, disabilityBand ? `(${disabilityBand})` : null]
                      .filter(Boolean)
                      .join(' - ')
                  : 'No'
              }
              pending={pendingByType.get('DISABILITY_PARTICULARS')}
              onRequestCorrection={() => setRequestModalType('DISABILITY_PARTICULARS')}
            />
          </div>
        </Card>
      )}

      <div>
        <h2 className="mb-2 text-sm font-semibold text-slate-700">My Requests</h2>
        {myRequestsQuery.isLoading ? (
          <LoadingState label="Loading..." />
        ) : !myRequestsQuery.data || myRequestsQuery.data.length === 0 ? (
          <p className="text-sm text-slate-500">No correction requests raised yet.</p>
        ) : (
          <div className="space-y-2">
            {myRequestsQuery.data.map((request) => (
              <Card key={request.id}>
                <div className="flex items-start justify-between gap-3">
                  <div>
                    <div className="flex items-center gap-2">
                      <span className="text-sm font-medium text-slate-800">{request.requestNumber}</span>
                      <Badge tone={STATUS_TONE[request.status]}>{request.status}</Badge>
                      <span className="text-xs text-slate-500">{PARTICULAR_LABELS[request.particularType]}</span>
                    </div>
                    <p className="mt-1 text-xs text-slate-500">Raised {formatDate(request.raisedAt)}</p>
                    <p className="mt-1 text-xs text-slate-600">{request.reason}</p>
                    {request.reviewRemarks && <p className="mt-1 text-xs text-slate-500">HR remarks: {request.reviewRemarks}</p>}
                  </div>
                  {request.status === 'PENDING' && (
                    <SecondaryButton onClick={() => withdrawMutation.mutate(request.id)} disabled={withdrawMutation.isPending}>
                      Withdraw
                    </SecondaryButton>
                  )}
                </div>
              </Card>
            ))}
          </div>
        )}
      </div>

      {requestModalType && (
        <PersonalParticularsChangeRequestModal
          particularType={requestModalType}
          current={profile ?? null}
          currentEmployee={employee ?? null}
          onClose={() => setRequestModalType(null)}
        />
      )}
    </div>
  )
}

function ParticularRow({
  label,
  currentDisplay,
  pending,
  onRequestCorrection,
}: {
  label: string
  currentDisplay: string
  pending?: PersonalParticularsChangeRequestResponse
  onRequestCorrection: () => void
}) {
  return (
    <div className="rounded-md border border-slate-200 p-3">
      <p className="text-xs font-medium uppercase tracking-wide text-slate-500">{label}</p>
      <p className="mt-1 text-sm text-slate-800">{currentDisplay}</p>
      {pending ? (
        <Badge tone="warning">Correction request {pending.requestNumber} pending</Badge>
      ) : (
        <SecondaryButton onClick={onRequestCorrection}>Request Correction</SecondaryButton>
      )}
    </div>
  )
}
