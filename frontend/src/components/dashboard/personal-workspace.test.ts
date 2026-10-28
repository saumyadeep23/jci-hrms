import { describe, expect, it } from 'vitest'
import { FileText } from 'lucide-react'
import { personalWorkspaceGroups } from './personal-workspace'
import { dashboardNavItemsForRoles } from '../layout/nav-config'
const item = (to: string, label: string) => ({ to, label, icon: FileText, roles: [] })
describe('personal workspace organization', () => {
  it('groups by module, sorts module headings and actions alphabetically, and gives every module a distinct color', () => {
    const groups = personalWorkspaceGroups([
      item('/tds-workspace', 'Dashboard'), item('/attendance', 'Attendance & Facial Punch'),
      item('/leaves', 'Apply & My Leaves'), item('/leave-approvals', 'Sanction / Forwarding Workbench'),
      item('/self-service/leave/encashment', 'EL Encashment'), item('/pf-statement', 'CPF Passbook'),
      item('/form16', 'Form-16'), item('/ess/personal-particulars', 'Personal Particulars'),
    ])
    expect(groups.map((group) => group.label)).toEqual(['Attendance & Shifts', 'CPF Trust', 'Leave Management', 'PIMS Workspace', 'TDS Workspace'])
    expect(groups.find((group) => group.id === 'leave')?.items.map((action) => action.label)).toEqual(['Apply & My Leaves', 'EL Encashment', 'Sanction / Forwarding Workbench'])
    expect(groups.find((group) => group.id === 'tds')?.items.map((action) => action.label)).toEqual(['Form-16', 'TDS Overview & Salary Tax Review'])
    expect(new Set(groups.map((group) => group.color)).size).toBe(groups.length)
  })
  it('keeps each destination once and excludes the home link', () => {
    const groups = personalWorkspaceGroups([item('/', 'Dashboard'), item('/attendance', 'Attendance'), item('/attendance', 'Duplicate')])
    expect(groups.flatMap((group) => group.items.map((action) => action.to))).toEqual(['/attendance'])
  })
  it('retains authorized actions without adding privileged routes for a baseline user', () => {
    const authorized = dashboardNavItemsForRoles(['USER'])
    const rendered = personalWorkspaceGroups(authorized).flatMap((group) => group.items)
    expect(new Set(rendered.map((action) => action.to))).toEqual(new Set(authorized.filter((action) => action.to !== '/').map((action) => action.to)))
    expect(rendered.map((action) => action.to)).not.toContain('/admin/users')
    expect(rendered.every((action) => action.label !== 'Dashboard')).toBe(true)
  })
})
