import { PayrollReadinessPage } from '../../PayrollReadinessPage'

/** Payroll Workspace's Payroll Readiness tab - the standalone page embedded as-is (minus its own PageHeader, which would otherwise duplicate the workspace tab's own title), so its own logic/tests are not duplicated. The standalone /claims-bill-workspace/payroll-readiness route stays available separately, with its header intact. */
export function PayrollReadinessEmbeddedTab() {
  return <PayrollReadinessPage showHeader={false} />
}
