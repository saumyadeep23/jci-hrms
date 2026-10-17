import { useParams } from 'react-router-dom'
import { useAuth } from '../../auth/AuthContext'
import { ErrorState, PageHeader } from '../../components/common/ui'
import { PersonalFileDocumentsPanel } from '../../components/epf/PersonalFileDocumentsPanel'

/**
 * e-Personal File documents. `/ess/personal-file` is the signed-in employee's own file; `/personal-file/:employeeId` is the HR view. The route guard is only a first gate:
 * the server decides what is visible and which actions exist (capabilities), and re-authorises every call.
 */
export function PersonalFilePage() {
  const { employeeId: param } = useParams()
  const { employeeId: self } = useAuth()
  const employeeId = param ? Number(param) : self
  if (employeeId === null || employeeId === undefined || Number.isNaN(employeeId)) return <ErrorState message="No employee is selected." />
  return (
    <div className="space-y-4">
      <PageHeader title="e-Personal File" description="Documents, their verification status and version history. A new version stays pending until it is verified; the current version is not replaced before then." />
      <PersonalFileDocumentsPanel employeeId={employeeId} />
    </div>
  )
}
