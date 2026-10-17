import axios from 'axios'
import { formatInstantIST } from '../../../lib/date'
import { apiClient } from '../../../api/client'
export interface Application {
  id: number; applicationRef: string | null; employeeCode: string; entitlementId: number; ltcType: string
  status: string; scrutinyRoute: string; advance: boolean; journeyFrom: string; journeyTo: string
  journeyStartDate: string; journeyEndDate: string; journeyMode: string; travelCategory: string
  journeyBusinessDate: string; advanceRequested?: boolean | null; placeToBeVisited?: string | null
  almsLeaveApplicationId: number | null; travellersSnapshot: string | null
  applicationRemarks: string; sanctionId: number | null; scrutinyOfficerCode: string | null; version?: number
}
export interface Entitlement {
  id: number; entitlementType: string; regime: string; blockStartYear: number; blockEndYear: number
  subBlockStartYear: number | null; subBlockEndYear: number | null; originalValidityStart: string
  originalValidityEnd: string; carryForward: boolean; carryForwardValidityEnd: string | null
  govtExtensionNotificationRef?: string | null; govtExtensionValidityEnd?: string | null
  effectiveValidityEnd?: string | null; status: string
}
export interface Traveller { dependentId: number; name: string; relationship: string; dateOfBirth?: string | null }
export interface EmployeeParticulars {
  employeeId: number; employeeCode: string; fullName: string; dateOfJoining: string
  departmentCode: string | null; departmentName: string | null; designationTitle: string | null
  gradeScaleCode: string | null; employeeStatus: string; mobile: string | null
}
export interface Context {
  employee: EmployeeParticulars
  homeTown: { resolvedHomeTown: string | null; homeTownSource: string | null; resolvable: boolean }
  approvedTravellers: Traveller[]
  leaveValidation: { leaveApplicationId: number; currentStatus: string; validForReference: boolean; validForSanction: boolean; startDate: string; endDate: string } | null
  tadaEntitlement: { configurationState: string; classLabel?: string; classCode?: string; derivedFrom: string; resolvable: boolean }
  allMandatoryDataPresent: boolean
  missingDataReasons: string[]
}
export interface JourneyLeg {
  id: number; applicationId: number; sequenceNo: number; fromPlace: string; toPlace: string
  journeyDate: string; journeyMode: string; travelCategory: string
  resolutionState: string | null; resolvedClassCode: string | null; resolvedClassLabel: string | null
  resolvedPolicyCode: string | null; resolvedPolicyVersion: number | null; resolvable: boolean
}
export interface Sanction {
  id: number; sanctionReference: string; entitlementType: string
  blockStartYear: number | null; blockEndYear: number | null
  journeyFrom: string | null; journeyTo: string | null
  journeyStartDate: string | null; journeyEndDate: string | null
  sanctionedAt: string
}
export interface History { id: number; actionType: string; actorEmployeeCode: string; actionReason: string | null; actedAt: string; supplementaryData?: string | null }
export const portal = (code: string) => `/v1/ltc/portal/employee/${encodeURIComponent(code)}`
export function errorMessage(error: unknown) { if (axios.isAxiosError(error)) return error.response?.data?.message || error.response?.data?.detail || error.message; return error instanceof Error ? error.message : 'Unable to complete LTC action' }
export const dateTime = (value: string) => formatInstantIST(value).replace(/\//g, '-') + ' IST'
export async function workflowAction(id: number, action: string, reason: string) {
  return (await apiClient.post<Application>(`/v1/ltc/workbench/applications/${id}/${action}`, { reason })).data
}
export function LtcHistory({ rows }: { rows: History[] }) {
  return <ol aria-label="Application history" className="space-y-2">{rows.map(row => <li key={row.id} className="rounded border p-2 text-sm">{row.actionType} · Employee Code {row.actorEmployeeCode} · {dateTime(row.actedAt)}{row.actionReason && <p>{row.actionReason}</p>}{row.actionType==='SANCTION' && row.supplementaryData && <p>Sanction Reference: {JSON.parse(row.supplementaryData).sanctionReference}</p>}</li>)}</ol>
}
