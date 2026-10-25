import { Card } from '../../../../components/common/ui'
import { EligibilityPanel } from '../shared/EligibilityPanel'
import { useCeaWorkspace } from '../CeaWorkspaceContext'
import type { CeaWorkspaceTabKey } from '../CeaWorkspacePage'

/** Employee Eligibility tab: Family Register details and this academic year's claim eligibility, each dependent linking into the Claim Form. */
export function EligibilityTab({ onNavigateToTab, onSelectDependent }: {
  onNavigateToTab: (tab: CeaWorkspaceTabKey) => void
  onSelectDependent: (dependentId: number) => void
}) {
  const { academicYear, setAcademicYear } = useCeaWorkspace()

  return (
    <div className="space-y-4">
      <Card className="!p-4">
        <div className="flex flex-wrap items-end justify-between gap-3">
          <div>
            <h2 className="text-sm font-semibold text-slate-700">Employee Eligibility</h2>
            <p className="mt-0.5 text-xs text-slate-500">Family Register details and academic-year claim eligibility.</p>
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Academic Year</label>
            <input
              value={academicYear}
              onChange={(e) => setAcademicYear(e.target.value)}
              className="rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
        </div>
      </Card>
      <EligibilityPanel
        academicYear={academicYear}
        onSelectDependent={(dependentId) => {
          onSelectDependent(dependentId)
          onNavigateToTab('claim-form')
        }}
      />
    </div>
  )
}
