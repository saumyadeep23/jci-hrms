import { ClaimsBillPayrollBatchPage } from '../../ClaimsBillPayrollBatchPage'

/** Payroll Workspace's Batch Initiation tab - the standalone page embedded as-is (minus its own PageHeader, which would otherwise duplicate the workspace tab's own title). The standalone /claims-bill-workspace/payroll-batches route stays available separately, with its header intact. */
export function BatchInitiationEmbeddedTab() {
  return <ClaimsBillPayrollBatchPage showHeader={false} />
}
