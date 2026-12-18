import type { ReactNode } from 'react'
import { Card, Badge } from '../common/ui'
import { formatDate } from '../../lib/date'
import { label, type RouteStep, type TourForm, type TourView } from './types'

export const tourInput = 'mt-1 w-full rounded-md border border-slate-300 bg-white px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-brand-forest/30 disabled:bg-slate-50'
export const tourTone = (s: string) => s === 'APPROVED' ? 'success' : ['REJECTED', 'CANCELLED'].includes(s) ? 'danger' : ['PENDING_APPROVAL', 'RETURNED'].includes(s) ? 'warning' : 'neutral'
export function TourField({ title, children }: { title: string; children: ReactNode }) { return <label className="block text-sm font-medium text-slate-600">{title}{children}</label> }
export function TourSection({ title, children }: { title: string; children: ReactNode }) { return <Card><h2 className="mb-4 text-base font-semibold text-slate-800">{title}</h2>{children}</Card> }
export function RoutePanel({ route, position }: { route: RouteStep[]; position?: number }) {
  return <TourSection title="Approval route">{route.length ? <ol className="space-y-4">{route.map((s, i) => <li key={`${s.employeeId}-${i}`} className="flex gap-3 text-sm"><span className={`flex h-7 w-7 shrink-0 items-center justify-center rounded-full ${position === i ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600'}`}>{i + 1}</span><div><p className="font-semibold text-slate-700">{s.name}</p><p className="text-xs text-slate-500">{s.designation}</p><p className="mt-1 text-xs text-brand-forest">{i === route.length - 1 ? 'Final approving authority' : 'Recommending / forwarding authority'}</p></div></li>)}</ol> : <p className="text-sm text-slate-500">Route is resolved from the existing leave approval configuration.</p>}</TourSection>
}
export function TourSummary({ tour, form, download }: { tour?: TourView; form: TourForm; download?: (doc: string, name: string) => void }) {
  return <div className="space-y-4 text-sm text-slate-700">
    {tour && <div><strong>{tour.reference}</strong> · {tour.employeeName} · {tour.designation} <Badge tone={tourTone(tour.status)}>{label(tour.status)}</Badge>{tour.postFacto && <Badge tone="warning">Post Facto</Badge>}</div>}
    <dl className="grid gap-3 sm:grid-cols-2">
      <div><dt className="text-slate-400">Tour type / duration</dt><dd>{label(form.tourType)} · {label(form.duration)}</dd></div>
      <div><dt className="text-slate-400">Period</dt><dd>{formatDate(form.startDate)} ({label(form.startSession)}) — {formatDate(form.endDate)} ({label(form.endSession)})</dd></div>
      <div><dt className="text-slate-400">From / destination</dt><dd>{form.origin} → {form.destination}</dd></div>
      <div><dt className="text-slate-400">Office vehicle</dt><dd>{form.officeVehicleRequired ? 'Requested — allocation is separate from tour sanction' : 'Not requested'}</dd></div>
    </dl>
    <div><p className="text-slate-400">Purpose of tour</p><p className="whitespace-pre-wrap">{form.purpose}</p></div>
    {form.delayedReason && <div className="rounded-lg border border-amber-200 bg-amber-50 p-3"><strong>Reason for delayed submission</strong><p className="whitespace-pre-wrap">{form.delayedReason}</p></div>}
    <div className="overflow-x-auto"><table className="w-full text-left text-sm"><caption className="mb-2 text-left font-semibold">Proposed journeys</caption><thead className="bg-slate-50"><tr>{['From', 'To', 'Date', 'Transport'].map(h => <th key={h} className="p-2">{h}</th>)}</tr></thead><tbody>{form.journeys.map((j, i) => <tr key={i} className="border-t border-slate-100"><td className="p-2">{j.origin}</td><td className="p-2">{j.destination}</td><td className="p-2">{formatDate(j.date)}</td><td className="p-2">{label(j.mode)}{j.otherMode ? `: ${j.otherMode}` : ''}</td></tr>)}</tbody></table></div>
    {form.officeVehicleRequired && <div><h3 className="mb-2 font-semibold">Office vehicle requirements</h3>{form.vehicles.map((v, i) => <p key={i} className="mb-2 rounded bg-slate-50 p-3">{label(v.requirement)} · {formatDate(v.pickupAt.slice(0, 10))} {v.pickupAt.slice(11, 16)} · {v.pickup} → {v.drop}{v.returnAt ? ` · Return ${formatDate(v.returnAt.slice(0, 10))} ${v.returnAt.slice(11, 16)}` : ''}</p>)}</div>}
    {form.remarks && <p className="whitespace-pre-wrap"><strong>Remarks: </strong>{form.remarks}</p>}
    {!!tour?.documents.length && <div><h3 className="font-semibold">Supporting documents</h3>{tour.documents.map(d => download ? <button key={d.id} type="button" className="mr-3 mt-2 text-brand-forest underline" onClick={() => download(d.id, d.name)}>{d.name}</button> : <p key={d.id} className="mt-2">{d.name}</p>)}</div>}
  </div>
}
