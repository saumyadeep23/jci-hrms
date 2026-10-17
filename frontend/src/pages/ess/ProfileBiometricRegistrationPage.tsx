import { useQuery } from '@tanstack/react-query'
import { Fingerprint } from 'lucide-react'
import { apiClient } from '../../api/client'
import { Badge, Card, ErrorState, LoadingState, PageHeader } from '../../components/common/ui'
import type { BiometricReviewStatus, FaceStatusResponse } from '../../types/api'

const STATUS_TONE: Record<BiometricReviewStatus, 'neutral' | 'success' | 'warning' | 'danger' | 'brand'> = {
  PENDING_REVIEW: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
  SUSPENDED: 'danger',
  RE_REGISTRATION_REQUIRED: 'warning',
}
const STATUS_LABELS: Record<BiometricReviewStatus, string> = {
  PENDING_REVIEW: 'Pending Review',
  APPROVED: 'Approved',
  REJECTED: 'Rejected',
  SUSPENDED: 'Suspended',
  RE_REGISTRATION_REQUIRED: 'Re-registration Required',
}
const GUIDANCE: Record<'NOT_REGISTERED' | BiometricReviewStatus, string> = {
  NOT_REGISTERED: 'You have not yet registered your biometric identity. Open the JCI HRMS mobile app and follow the guided face-registration flow - this cannot be done from a web browser.',
  PENDING_REVIEW: 'Your enrolment is awaiting review by System Administration or HR Administration. You will be able to use biometric attendance once it is approved.',
  APPROVED: 'Your biometric registration is approved and active. You can use biometric attendance from an approved mobile device.',
  REJECTED: 'Your enrolment was rejected. Please open the JCI HRMS mobile app to re-submit a fresh, guided face registration.',
  SUSPENDED: 'Your biometric registration has been suspended. Contact a System Administrator or HR Administrator to resolve this before re-enrolling.',
  RE_REGISTRATION_REQUIRED: 'Your enrolment needs to be redone. Open the JCI HRMS mobile app to complete a fresh, guided face registration.',
}

/**
 * Profile > Biometric Registration - STATUS ONLY. Enrollment itself is guided live in-app mobile
 * camera capture (per the anti-spoofing requirement: mobile-app-only, no browser/webcam workflow,
 * and no real on-device face-embedding model is available to this web frontend) - this page never
 * requests camera access or accepts a file upload, it only reflects server-side review state.
 */
export function ProfileBiometricRegistrationPage() {
  const { data, isLoading, isError } = useQuery({
    queryKey: ['biometric-face-status'],
    queryFn: async () => (await apiClient.get<FaceStatusResponse>('/attendance/identity/face/status')).data,
  })

  const state: 'NOT_REGISTERED' | BiometricReviewStatus = !data || !data.enrolled || !data.reviewStatus ? 'NOT_REGISTERED' : data.reviewStatus

  return (
    <div>
      <PageHeader title="Biometric Registration" description="Status of your face-recognition enrolment for biometric attendance." />
      <div className="max-w-xl">
        <Card>
          <h2 className="mb-3 flex items-center gap-1.5 text-sm font-semibold text-slate-700">
            <Fingerprint size={15} /> My Biometric Registration
          </h2>

          {isLoading && <LoadingState label="Loading your biometric registration status..." />}
          {isError && <ErrorState message="Could not load your biometric registration status." />}

          {!isLoading && !isError && (
            <div className="space-y-3">
              <div className="flex items-center justify-between rounded-md border border-slate-200 px-3 py-2">
                <span className="text-sm font-medium text-slate-700">Status</span>
                {state === 'NOT_REGISTERED' ? (
                  <Badge tone="neutral">Not Registered</Badge>
                ) : (
                  <Badge tone={STATUS_TONE[state]}>{STATUS_LABELS[state]}</Badge>
                )}
              </div>

              {data?.enrolled && (
                <p className="text-xs text-slate-400">Enrolment version {data.templateVersion}{data.enrollmentMode === 'REMOTE' ? ' · Remote enrolment' : ''}</p>
              )}

              {data?.rejectedReason && (
                <p className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700">
                  <span className="font-medium">Reason: </span>{data.rejectedReason}
                </p>
              )}
              {data?.suspendedReason && (
                <p className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700">
                  <span className="font-medium">Reason: </span>{data.suspendedReason}
                </p>
              )}

              <p className="text-sm text-slate-600">{GUIDANCE[state]}</p>
            </div>
          )}
        </Card>
      </div>
    </div>
  )
}
