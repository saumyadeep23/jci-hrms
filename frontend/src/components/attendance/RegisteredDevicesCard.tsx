import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Smartphone } from 'lucide-react'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import { useToast } from '../common/ToastProvider'
import { Badge, Card, LoadingState, PrimaryButton } from '../common/ui'
import type { DeviceApprovalStatus, DeviceRegistrationRequest, DeviceType, RegisteredDeviceResponse } from '../../types/api'

const STATUS_TONE: Record<DeviceApprovalStatus, 'neutral' | 'success' | 'warning' | 'danger' | 'brand'> = {
  PENDING_REVIEW: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
  SUSPENDED: 'danger',
  REVOKED: 'danger',
}
const STATUS_LABELS: Record<DeviceApprovalStatus, string> = {
  PENDING_REVIEW: 'Pending Review',
  APPROVED: 'Approved',
  REJECTED: 'Rejected',
  SUSPENDED: 'Suspended',
  REVOKED: 'Revoked',
}
export const DEVICE_TYPE_LABELS: Record<DeviceType, string> = {
  ANDROID_MOBILE: 'Android',
  IOS_MOBILE: 'iOS',
  LAPTOP_DESKTOP_WEB: 'Laptop/Desktop (Web)',
  LAPTOP_DESKTOP_CLIENT: 'Laptop/Desktop (Client)',
  BIOMETRIC_TERMINAL: 'Biometric Terminal',
}

const DEVICE_IDENTIFIER_KEY = 'jci-hrms-device-identifier'

/** A stable per-browser identifier, persisted in localStorage - re-registering from the same browser reuses it, matching the backend's unique (employee, deviceIdentifier) constraint and its reset-to-pending-on-re-register behavior. */
export function getOrCreateDeviceIdentifier(): string {
  let id = localStorage.getItem(DEVICE_IDENTIFIER_KEY)
  if (!id) {
    id = crypto.randomUUID()
    localStorage.setItem(DEVICE_IDENTIFIER_KEY, id)
  }
  return id
}

/** Mobile OS vs Desktop/Browser, per UAT issue #5's "Register Current Device" requirement. */
function detectDeviceType(): DeviceType {
  const ua = navigator.userAgent
  if (/android/i.test(ua)) return 'ANDROID_MOBILE'
  if (/iphone|ipad|ipod/i.test(ua)) return 'IOS_MOBILE'
  return 'LAPTOP_DESKTOP_WEB'
}

function detectDeviceName(): string {
  const ua = navigator.userAgent
  if (/android/i.test(ua)) return 'Android Device'
  if (/iphone|ipad/i.test(ua)) return 'iOS Device'
  if (/windows/i.test(ua)) return 'Windows Browser'
  if (/mac os/i.test(ua)) return 'macOS Browser'
  return 'Web Browser'
}

const MAX_ACTIVE_DEVICES = 2
const ACTIVE_STATUSES: DeviceApprovalStatus[] = ['PENDING_REVIEW', 'APPROVED']

/** Attendance & Facial Punch page's "My Registered Devices" card (ALMS operational gap #3, ESS side). Also used standalone as Profile &gt; My Devices. */
export function RegisteredDevicesCard() {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const [friendlyName, setFriendlyName] = useState('')
  const [replacesDeviceId, setReplacesDeviceId] = useState<number | null>(null)

  const { data, isLoading, isError } = useQuery({
    queryKey: ['registered-devices-mine'],
    queryFn: async () => (await apiClient.get<RegisteredDeviceResponse[]>('/v1/attendance/devices/mine')).data,
  })

  const registerMutation = useMutation({
    mutationFn: async () => {
      const payload: DeviceRegistrationRequest = {
        deviceName: friendlyName.trim() || detectDeviceName(),
        deviceType: detectDeviceType(),
        deviceIdentifier: getOrCreateDeviceIdentifier(),
        platform: navigator.userAgent.slice(0, 100) || null,
        replacesDeviceId,
      }
      await apiClient.post('/v1/attendance/devices/register', payload)
    },
    onSuccess: () => {
      show({ tone: 'success', message: 'Device registered - awaiting admin approval.' })
      // Refreshes the table above immediately so the new PENDING_REVIEW row is visible without a manual reload.
      queryClient.invalidateQueries({ queryKey: ['registered-devices-mine'] })
      setFriendlyName('')
      setReplacesDeviceId(null)
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not register this device.') }),
  })

  const currentDeviceId = getOrCreateDeviceIdentifier()
  const currentDeviceRegistered = (data ?? []).some((d) => d.deviceIdentifier === currentDeviceId)
  const activeDevices = (data ?? []).filter((d) => ACTIVE_STATUSES.includes(d.status))
  const atCap = activeDevices.length >= MAX_ACTIVE_DEVICES
  const hasApprovedMobile = (data ?? []).some((d) => d.status === 'APPROVED' && d.isMobile)
  const canRegister = !currentDeviceRegistered && (!atCap || replacesDeviceId !== null)

  return (
    <Card>
      <h2 className="mb-3 flex items-center gap-1.5 text-sm font-semibold text-slate-700">
        <Smartphone size={15} /> My Registered Devices
      </h2>

      {isLoading && <LoadingState label="Loading your devices..." />}
      {isError && <p className="text-sm text-red-600">Could not load your registered devices.</p>}

      {data && (
        <div className="space-y-2">
          {data.length === 0 && <p className="text-sm text-slate-500">No devices registered yet.</p>}
          {data.map((device) => (
            <div key={device.id} className="rounded-md border border-slate-200 px-3 py-2 text-sm">
              <div className="flex items-center justify-between">
                <p className="font-medium text-slate-700">
                  {device.deviceName} {device.isMobile && <span className="ml-1 rounded bg-slate-100 px-1.5 py-0.5 text-[10px] font-medium text-slate-500">MOBILE</span>}
                </p>
                <Badge tone={STATUS_TONE[device.status]}>{STATUS_LABELS[device.status]}</Badge>
              </div>
              <p className="mt-0.5 text-xs text-slate-400">
                {DEVICE_TYPE_LABELS[device.deviceType]} · {device.deviceIdentifier.slice(0, 8)}... · Registered{' '}
                {formatDate(device.createdAt)}
              </p>
              {device.rejectedReason && <p className="mt-1 text-xs text-red-600">Rejected: {device.rejectedReason}</p>}
              {device.suspendedReason && <p className="mt-1 text-xs text-red-600">Suspended: {device.suspendedReason}</p>}
            </div>
          ))}
          {!hasApprovedMobile && activeDevices.length > 0 && (
            <p className="rounded-md bg-amber-50 px-3 py-2 text-xs text-amber-700">
              At least one of your approved devices must be a mobile device - biometric attendance needs it.
            </p>
          )}
        </div>
      )}

      {!currentDeviceRegistered && atCap && (
        <div className="mt-4">
          <p className="text-xs text-slate-500">
            You already have {MAX_ACTIVE_DEVICES} active devices. Choose one to replace with this device:
          </p>
          <select
            value={replacesDeviceId ?? ''}
            onChange={(e) => setReplacesDeviceId(e.target.value ? Number(e.target.value) : null)}
            className="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          >
            <option value="">Select a device to replace...</option>
            {activeDevices.map((d) => (
              <option key={d.id} value={d.id}>
                {d.deviceName} ({DEVICE_TYPE_LABELS[d.deviceType]})
              </option>
            ))}
          </select>
        </div>
      )}

      {!currentDeviceRegistered && (
        <input
          value={friendlyName}
          onChange={(e) => setFriendlyName(e.target.value)}
          placeholder={`Friendly name (optional, defaults to "${detectDeviceName()}")`}
          maxLength={150}
          className="mt-4 w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
        />
      )}
      <PrimaryButton
        onClick={() => registerMutation.mutate()}
        disabled={registerMutation.isPending || !canRegister}
        className="mt-2 w-full justify-center"
      >
        {currentDeviceRegistered
          ? 'This Device Is Already Registered'
          : registerMutation.isPending
            ? 'Registering...'
            : atCap && !replacesDeviceId
              ? 'Select a Device to Replace'
              : 'Register Current Device'}
      </PrimaryButton>
    </Card>
  )
}
