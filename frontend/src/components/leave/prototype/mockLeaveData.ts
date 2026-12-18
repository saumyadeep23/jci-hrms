import type { LeaveApplication, Scenario } from '../../../types/leave'
export const scenarios: Scenario[] = ['Standard request', 'Low balance', 'Team overlap', 'Handover pending', 'Medical attachment', 'Long reason and audit', 'Missing optional information', 'Loading', 'Retrieval error', 'Completed application']
export function dateLabel(date: string) { return new Date(`${date}T12:00:00Z`).toLocaleDateString('en-IN', { day: 'numeric', month: 'short', timeZone: 'UTC' }) }
export function shiftDate(date: string, days: number) { const value = new Date(`${date}T12:00:00Z`); value.setUTCDate(value.getUTCDate() + days); return value.toISOString().slice(0, 10) }
export function mockLeaveData(scenario: Scenario): LeaveApplication {
  const medical = scenario === 'Medical attachment'
  const data: LeaveApplication = {
    reference: '#LA-2026-892', submitted: '3 Nov 2026, 10:15 IST', status: 'Pending Approval', authority: 'Priya Menon · Department Head', nextAuthority: 'R. K. Sharma · Regional Director',
    employee: { name: 'Ananya Sen', code: 'JCI-02801', designation: 'Senior Accounts Officer', department: 'Finance & Accounts', office: 'Head Office · Kolkata' },
    type: medical ? 'Medical' : 'EL', start: '2026-11-09', end: '2026-11-11', days: 3, calendarDays: 3, session: 'Full days',
    reason: medical ? 'Medical rest as advised by the treating physician. Supporting sample certificate attached.' : 'Travelling to Siliguri to attend a family ceremony. Monthly reconciliation will be completed before departure, and pending vendor queries will be shared with the nominated officer.',
    prefix: '7–8 Nov · weekend', suffix: 'None', stationLeave: true, contact: '+91 90000 12345 (fictional)', address: 'Sample family residence, Siliguri, West Bengal',
    handover: { name: 'Arjun Das', designation: 'Accounts Officer · Finance & Accounts', assigned: true, acceptedAt: '3 Nov 2026, 11:30 IST' },
    balances: [{ type: 'EL', available: 24, debit: medical ? 0 : 3 }, { type: 'CL', available: 6, debit: 0 }, { type: 'Medical', available: 12, debit: medical ? 3 : 0 }, { type: 'RH', available: 1, debit: 0 }],
    overlaps: [{ date: '2026-11-09', approved: ['Rahul Bose'], pending: [] }], threshold: 1,
    documents: [], audit: [{ id: 'submitted', actor: 'Ananya Sen', action: 'Application submitted', timestamp: '3 Nov 2026, 10:15 IST', recipient: 'S. Mukherjee · Section Head', remarks: 'Requested three full days.' }, { id: 'forwarded', actor: 'S. Mukherjee', action: 'Recommended and forwarded', timestamp: '3 Nov 2026, 12:00 IST', recipient: 'Priya Menon · Department Head', remarks: 'Please review the application and supporting context.' }],
  }
  if (scenario === 'Low balance') data.balances[0].available = 2
  if (scenario === 'Team overlap') data.overlaps = [0, 1, 2].map(offset => ({ date: shiftDate(data.start, offset), approved: ['Rahul Bose', 'Meera Roy'], pending: ['Dev Patel'] }))
  if (scenario === 'Handover pending') data.handover.acceptedAt = null
  if (medical) data.documents = [{ id: 'certificate', name: 'Sample medical certificate.svg', format: 'image', size: '1 KB', verification: 'Pending verification' }, { id: 'notes', name: 'Supporting notes.docx', format: 'other', size: '12 KB', verification: 'Not reviewed' }]
  if (scenario === 'Long reason and audit') { data.reason = `${data.reason} ${'All handover notes include task owners, due dates, and escalation contacts. '.repeat(8)}`; data.audit.splice(1, 0, { id: 'review', actor: 'S. Mukherjee', action: 'Initial review recorded', timestamp: '3 Nov 2026, 11:45 IST', recipient: 'Section review desk', remarks: 'Application details reviewed before forwarding.' }) }
  if (scenario === 'Missing optional information') { data.contact = ''; data.address = ''; data.stationLeave = false; data.reason = ''; data.handover = { name: '', designation: '', assigned: false, acceptedAt: null } }
  if (scenario === 'Completed application') { data.status = 'Approved'; data.authority = 'Completed'; data.audit.push({ id: 'approved', actor: 'Priya Menon', action: 'Approved', timestamp: '3 Nov 2026, 14:00 IST', recipient: 'Ananya Sen', remarks: 'Approved as per policy.' }); data.balances = data.balances.map(row => ({ ...row, available: row.available - row.debit, debit: 0 })) }
  return data
}
