import { ClaimFormPanel } from '../shared/ClaimFormPanel'
import type { CeaWorkspaceTabKey } from '../CeaWorkspacePage'

/** Employee Claim Form tab - thin wrapper around the shared ClaimFormPanel, also used by the ESS page. */
export function ClaimFormTab({ initialDependentId, onNavigateToTab }: {
  initialDependentId?: number
  onNavigateToTab: (tab: CeaWorkspaceTabKey) => void
}) {
  return <ClaimFormPanel initialDependentId={initialDependentId} onSubmitted={() => onNavigateToTab('claim-log')} />
}
