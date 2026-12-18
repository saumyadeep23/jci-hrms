export type DemoRole = 'Approving Authority' | 'Forwarding Authority' | 'Read-only'
export type LeaveAction = 'Approve' | 'Forward' | 'Send Back' | 'Reject'
export interface LeaveBalance { type: string; available: number; debit: number }
export interface HandoverDetails { name: string; designation: string; assigned: boolean; acceptedAt: string | null }
export interface OverlapAlert { date: string; approved: string[]; pending: string[] }
export interface WorkflowAuditStep { id: string; actor: string; action: string; timestamp: string; recipient: string; remarks: string }
export interface LeaveDocument { id: string; name: string; format: 'image' | 'other'; size: string; verification: string }
export interface LeaveApplication {
  reference: string; submitted: string; status: string; authority: string; nextAuthority: string;
  employee: { name: string; code: string; designation: string; department: string; office: string };
  type: string; start: string; end: string; days: number; calendarDays: number; session: string;
  reason: string; prefix: string; suffix: string; stationLeave: boolean; contact: string; address: string;
  handover: HandoverDetails; balances: LeaveBalance[]; overlaps: OverlapAlert[]; threshold: number;
  documents: LeaveDocument[]; audit: WorkflowAuditStep[];
}
export type Scenario = 'Standard request' | 'Low balance' | 'Team overlap' | 'Handover pending' | 'Medical attachment' | 'Long reason and audit' | 'Missing optional information' | 'Loading' | 'Retrieval error' | 'Completed application'
