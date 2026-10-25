import { PayrollMastersPage } from '../../../admin/master/payroll/PayrollMastersPage'

/** Payroll Workspace's Payroll Masters tab - consolidates Salary Heads, DA, HRA, TA/DA, NPS, Professional Tax, Procurement Allowance, Recreation/Welfare Club, Remote Area Allowance, statutory parameters by embedding the existing master console wholesale (its own sub-tabs), rather than duplicating any master-data logic. The standalone /admin/payroll/masters route stays available separately. */
export function PayrollMastersEmbeddedTab() {
  return <PayrollMastersPage embedded />
}
