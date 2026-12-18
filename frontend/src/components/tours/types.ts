export type TourDuration = 'FIRST_HALF' | 'SECOND_HALF' | 'FULL_DAY' | 'MULTIPLE_DAYS'
export type Session = 'FIRST_HALF' | 'SECOND_HALF'
export interface Journey { origin: string; destination: string; date: string; mode: string; otherMode: string }
export interface Vehicle { requirement: string; pickupAt: string; returnAt: string | null; pickup: string; drop: string }
export interface TourForm {
  tourType: 'LOCAL' | 'OUTSTATION'; duration: TourDuration; startDate: string; endDate: string
  startSession: Session; endSession: Session; origin: string; destination: string; purpose: string
  delayedReason: string; remarks: string; officeVehicleRequired: boolean; journeys: Journey[]; vehicles: Vehicle[]
}
export interface RouteStep { employeeId: number; name: string; designation: string | null; type: string }
export interface TourView {
  id: number; reference: string; employeeId: number; employeeCode: string; employeeName: string; designation: string
  status: string; postFacto: boolean; form: TourForm | null; route: RouteStep[]; routePosition: number
  currentAssigneeId: number | null; version: number; submittedAt: string | null; approvedAt: string | null; travelClaimId: number | null
  history: { action: string; actorId: number; actorName: string; remarks: string | null; at: string }[]
  documents: { id: string; name: string; mimeType: string; bytes: number }[]
}
export function istToday(): string { return new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Kolkata' }).format(new Date()) }
export function postFactoError(f: TourForm, today = istToday()): string | null {
  if (f.startDate >= today) return null
  if (f.endDate && (Date.parse(today + 'T00:00:00Z') - Date.parse(f.endDate + 'T00:00:00Z')) / 86400000 > 5) return 'Post facto submission is allowed only up to 5 calendar days after tour completion.'
  if (!f.delayedReason.trim()) return 'Reason for delayed submission is mandatory for post facto requests.'
  return null
}
export const label = (value: string) => value.toLowerCase().replaceAll('_', ' ').replace(/\b\w/g, c => c.toUpperCase())
