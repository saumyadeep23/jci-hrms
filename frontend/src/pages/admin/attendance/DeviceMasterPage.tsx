import { DeviceReviewQueue } from '../../../components/attendance/DeviceReviewQueue'
import { PageHeader } from '../../../components/common/ui'

/** ALMS operational gap #3 - admin review queue for employee-registered attendance devices, restricted to SYSTEM_ADMIN/HR_ADMIN via the DEVICE_REVIEW_VIEW/DEVICE_REVIEW_APPROVE permissions (see App.tsx and RegisteredDeviceController). The same queue also appears as a tab on EmployeeOnboardingPage (DeviceReviewQueue is shared, not duplicated). */
export function DeviceMasterPage() {
  return (
    <div>
      <PageHeader title="Registered Devices" description="Employee-registered mobile, laptop/desktop, and biometric-terminal devices for attendance punching" />
      <DeviceReviewQueue />
    </div>
  )
}
