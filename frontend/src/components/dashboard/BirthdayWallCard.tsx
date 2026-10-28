import { useQuery } from '@tanstack/react-query'
import { Cake } from 'lucide-react'
import { apiClient } from '../../api/client'

interface BirthdayEntry { fullName: string; designation: string; placeOfPosting: string; birthday: string }
export interface BirthdayWall { windowStart: string; windowEnd: string; today: BirthdayEntry[]; upcoming: BirthdayEntry[] }
const dateLabel = (date: string) => new Date(date + 'T12:00:00').toLocaleDateString('en-IN', { day: 'numeric', month: 'short' })

export function BirthdayWallCard() {
  const { data, isLoading, isError, refetch } = useQuery({
    queryKey: ['birthday-wall'],
    queryFn: async () => (await apiClient.get<BirthdayWall>('/dashboard/birthdays')).data,
    staleTime: 60_000,
    refetchInterval: 60_000,
  })
  function entries(people: BirthdayEntry[], upcoming = false) {
    return people.map((person, index) => <li key={person.fullName + person.birthday + index} className="text-xs leading-5 text-slate-700">
      <p><span className="font-semibold">{person.fullName}</span>, {person.designation}, {person.placeOfPosting}</p>
      {upcoming && <p className="text-[11px] font-medium text-rose-700">{dateLabel(person.birthday)}</p>}
    </li>)
  }
  return <section aria-labelledby="birthday-wall-title" className="rounded-xl border border-rose-200 bg-white p-5 shadow-sm">
    <div className="flex items-center gap-2"><Cake size={22} className="shrink-0 text-rose-600" aria-hidden="true" /><h2 id="birthday-wall-title" className="text-sm font-semibold text-slate-800">Birthday Wall</h2></div>
    {data && <p className="mt-1 text-[11px] text-slate-500">{dateLabel(data.windowStart)} – {dateLabel(data.windowEnd)}</p>}
    {isLoading && <p role="status" className="mt-3 text-xs text-slate-500">Loading birthdays…</p>}
    {isError && <div className="mt-3 text-xs text-slate-600"><p>Birthdays could not be loaded.</p><button type="button" onClick={() => void refetch()} className="mt-1 font-medium text-brand-forest hover:underline">Try again</button></div>}
    {data && !isError && <div className="mt-3 max-h-44 space-y-3 overflow-y-auto pr-1">
      <div><h3 className="text-xs font-semibold text-rose-800">Today's Birthdays</h3>{data.today.length ? <ul className="mt-1 space-y-2">{entries(data.today)}</ul> : <p className="mt-1 text-xs text-slate-500">No birthdays today.</p>}</div>
      <div className="border-t border-rose-100 pt-2"><h3 className="text-xs font-semibold text-rose-800">Upcoming this Week</h3>{data.upcoming.length ? <ul className="mt-1 space-y-2">{entries(data.upcoming, true)}</ul> : <p className="mt-1 text-xs text-slate-500">No birthdays in the next six days.</p>}</div>
    </div>}
  </section>
}
