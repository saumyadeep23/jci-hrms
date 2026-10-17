import { ApprovalAndReconciliationWorkbench } from '../../components/esb/ApprovalAndReconciliationWorkbench'
import { HrServiceBookWorkspace } from '../../components/esb/HrServiceBookWorkspace'
import { PageHeader } from '../../components/common/ui'

/** HR-only operational area for ESB legacy digitisation approvals and reconciliation. */
export function EsbHrWorkspacePage() {
  return (
    <div className="space-y-6">
      <PageHeader
        title="HR e-Service Book Workspace"
        description="Search employee service books and work legacy digitisation approvals, evidence exceptions, and reconciliation items."
      />
      <HrServiceBookWorkspace />
      <ApprovalAndReconciliationWorkbench />
    </div>
  )
}
