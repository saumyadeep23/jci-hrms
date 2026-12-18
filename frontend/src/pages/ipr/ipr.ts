import { apiClient } from '../../api/client'
import { savePdfDownload } from '../../lib/downloadPdf'

export interface IprProperty {
  id: string; type: string; description: string; address: string; district: string; state: string
  ownerKey: string; ownershipShare: number | null; acquiredOn: string; acquisitionMode: string
  acquiredFrom: string; presentValue: number | null; valuationNote: string; annualIncome: number | null
  sourceOfFunds: string; permissionReference: string; remarks: string
  area: string; natureOfLand: string; extentOfInterest: string; acquisitionCost: number | null
}
export interface IprMovable { id: string; category: string; ownerKey: string; description: string; amount: number | null; ownershipShare: number | null; institution: string; branch: string; investmentDate: string; scheme: string; registrationNumber: string; purchaseYear: number | null; weight: string; remarks: string }
export interface IprLiability { id: string; debtorKey: string; amount: number | null; creditorAddress: string; incurredOn: string; transactionDetails: string; remarks: string }
export interface IprForm { nilReturn: boolean; properties: IprProperty[]; declaration: boolean; nilMovables: boolean; movableAssets: IprMovable[]; nilLiabilities: boolean; liabilities: IprLiability[] }
export const declarationText = 'I hereby declare that the return enclosed namely, Forms I to IV are complete, true and correct to the best of my knowledge and belief, in respect of information due to be furnished by me under the provisions of section 44 of the Lokpal and Lokayuktas Act, 2013.'
export const movableCategories: Record<string, string> = { CASH: 'Cash in hand', BANK_DEPOSIT: 'Bank / financial institution / co-operative deposits', BONDS_SHARES_FUNDS: 'Bonds, debentures, shares & mutual funds', POSTAL_INSURANCE: 'NSS, postal savings & insurance policies', PF_NPS: 'Provident Fund / NPS', PERSONAL_ADVANCE: 'Personal loans / advances given & receivables', VEHICLE: 'Motor vehicles / aircraft / yachts / ships', JEWELLERY: 'Jewellery — gold / silver / precious stones', BULLION: 'Bullion — gold / silver / precious metals', OTHER: 'Other movable assets' }
export const movableCategoryGroups = [
  { number: '(i)', title: 'Cash in hand', keys: ['CASH'] },
  { number: '(ii)', title: 'Deposits in banks, financial institutions, NBFCs and co-operative societies', keys: ['BANK_DEPOSIT'] },
  { number: '(iii)', title: 'Bonds, debentures, shares, mutual funds and other investments', keys: ['BONDS_SHARES_FUNDS'] },
  { number: '(iv)', title: 'NSS, postal savings, insurance policies and financial instruments', keys: ['POSTAL_INSURANCE'] },
  { number: '(v)', title: 'Provident Fund / New Pension Scheme', keys: ['PF_NPS'] },
  { number: '(vi)', title: 'Personal loans / advances given and other receivables', keys: ['PERSONAL_ADVANCE'] },
  { number: '(vii)', title: 'Motor vehicles / aircraft / yachts / ships', keys: ['VEHICLE'] },
  { number: '(viii)', title: 'Jewellery and bullion (gold, silver, precious stones / metals)', keys: ['JEWELLERY', 'BULLION'] },
  { number: '(ix)', title: 'Any other movable assets', keys: ['OTHER'] },
]
export interface IprProfile {
  employeeId: number; employeeCode: string; name: string; designation: string | null; department: string | null
  posting: string | null; dateOfBirth: string | null; dateOfJoining: string | null; maritalStatus: string | null
  spouseName: string | null; spouseDob: string | null
  spousePublicPosition?: string | null; spouseSeparateReturn?: string | null
  dependents: { id: number; name: string; relationship: string; dateOfBirth: string | null; publicPosition?: string | null; separateReturn?: string | null }[]
}
export interface IprDraft {
  id?: number; reportingYear: number; deadline: string; editable: boolean; version: number; revision: number
  submittedAt?: string; updatedAt?: string; form: IprForm; profile: IprProfile
}
export interface IprSubmitted {
  id: number; reportingYear: number; revision: number; reference: string; submittedAt: string
  firstSubmittedAt: string; form: IprForm; profile: IprProfile
}
export interface IprHistory {
  id?: number; reportingYear: number; deadline: string; version?: number; revision?: number
  submittedAt?: string; lastSubmittedAt?: string; updatedAt?: string; status: string
}
export const input = 'w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-800 focus:border-brand-forest focus:outline-none focus:ring-2 focus:ring-brand-forest/15 disabled:bg-slate-50'
export const money = (n: number | null | undefined) => n == null ? 'Not declared' : new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', maximumFractionDigits: 2 }).format(n)
export const label = (s: string) => s.toLowerCase().replaceAll('_', ' ').replace(/^./, c => c.toUpperCase())
export function owner(p: IprProfile, key: string) {
  if (key === 'SELF') return `${p.name} (Self)`
  if (key === 'SPOUSE') return `${p.spouseName ?? 'Not recorded'} (Spouse)`
  const d = p.dependents.find(d => key === `DEPENDENT:${d.id}`)
  return d ? `${d.name} (${label(d.relationship)})` : 'Owner no longer in current HR records'
}
export function emptyProperty(): IprProperty {
  return { id: crypto.randomUUID(), type: 'HOUSE', description: '', address: '', district: '', state: '', ownerKey: 'SELF', ownershipShare: 100, acquiredOn: '', acquisitionMode: 'PURCHASE', acquiredFrom: '', presentValue: null, valuationNote: '', annualIncome: 0, sourceOfFunds: '', permissionReference: '', remarks: '', area: '', natureOfLand: '', extentOfInterest: '', acquisitionCost: null }
}
export function emptyMovable(): IprMovable { return { id: crypto.randomUUID(), category: 'CASH', ownerKey: 'SELF', description: '', amount: null, ownershipShare: 100, institution: '', branch: '', investmentDate: '', scheme: '', registrationNumber: '', purchaseYear: null, weight: '', remarks: '' } }
export function emptyLiability(): IprLiability { return { id: crypto.randomUUID(), debtorKey: 'SELF', amount: null, creditorAddress: '', incurredOn: '', transactionDetails: '', remarks: '' } }
export async function downloadIpr(id: number, year: number, revision?: number) {
  const { data } = await apiClient.get<Blob>(`/ipr/returns/${id}/pdf`, { params: { revision }, responseType: 'blob' })
  savePdfDownload(data, `IPR-${year}-${id}${revision ? `-v${revision}` : ''}.pdf`)
}
export interface Change { property: string; kind: 'Added' | 'Omitted' | 'Changed' | 'Unchanged'; fields: string[]; before?: IprProperty; after?: IprProperty }
export function compareReturns(before: IprForm, after: IprForm): Change[] {
  const previous = new Map(before.properties.map(p => [p.id, p]))
  const current = new Map(after.properties.map(p => [p.id, p]))
  const changes: Change[] = []
  for (const p of after.properties) {
    const old = previous.get(p.id)
    const fields = old ? (Object.keys(p) as (keyof IprProperty)[]).filter(k => k !== 'id' && String(old[k] ?? '') !== String(p[k] ?? '')) : []
    changes.push({ property: p.description, kind: !old ? 'Added' : fields.length ? 'Changed' : 'Unchanged', fields, before: old, after: p })
  }
  for (const p of before.properties) if (!current.has(p.id)) changes.push({ property: p.description, kind: 'Omitted', fields: [], before: p })
  return changes
}
