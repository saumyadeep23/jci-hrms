import { PageHeader } from '../../components/common/ui'
import { RegisteredDevicesCard } from '../../components/attendance/RegisteredDevicesCard'

/** Profile > My Devices - self-service device registration (max 2 active devices, at least 1 mobile). Admin review happens on "User Onboarding and Biometric Registration" > Device Review. */
export function ProfileDevicesPage() {
  return (
    <div>
      <PageHeader title="My Devices" description="Register the mobile and desktop devices you use for attendance. You may have up to 2 active devices, and at least one must be a mobile device." />
      <div className="max-w-xl">
        <RegisteredDevicesCard />
      </div>
    </div>
  )
}
