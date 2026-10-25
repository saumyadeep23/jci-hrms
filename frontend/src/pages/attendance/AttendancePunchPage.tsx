import { ShieldAlert } from 'lucide-react'
import { AttendanceDetailTable } from '../../components/attendance/AttendanceDetailTable'
import { MyLatePenaltiesCard } from '../../components/attendance/MyLatePenaltiesCard'
import { PageHeader } from '../../components/common/ui'

export function AttendancePunchPage() {
  return (
    <div>
      <PageHeader title="Biometric Attendance" description="Secure mobile-app-only attendance" />
      <div className="rounded-xl border border-amber-200 bg-amber-50 p-6 text-center">
        <ShieldAlert className="mx-auto mb-3 text-amber-700" size={32} aria-hidden="true" />
        <h2 className="text-base font-semibold text-amber-950">Biometric attendance is not available in a web browser</h2>
        <p className="mx-auto mt-2 max-w-2xl text-sm text-amber-900">
          Complete biometric registration and device approval first. Facial attendance can then be marked only from the secure HRMS mobile app, which verifies your approved device, live presence and face match.
        </p>
      </div>

      <div className="mt-6">
        <AttendanceDetailTable />
      </div>
      <MyLatePenaltiesCard />
    </div>
  )
}
