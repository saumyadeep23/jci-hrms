import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { CalendarDays, Clock, ScrollText, ShieldCheck, Users } from 'lucide-react'
import { apiClient } from '../api/client'
import { useAuth } from '../auth/AuthContext'
import { useMyEmploymentCategory } from '../auth/useMyEmploymentCategory'
import { Card, PageHeader } from '../components/common/ui'
import { BirthdayWallCard } from '../components/dashboard/BirthdayWallCard'
import { HolidayCalendarCard } from '../components/dashboard/HolidayCalendarCard'
import { dashboardNavItemsForRoles } from '../components/layout/nav-config'
import { personalWorkspaceGroups } from '../components/dashboard/personal-workspace'
import type { Page } from '../types/api'

function LiveClock() {
  const [now, setNow] = useState(new Date())
  useEffect(() => {
    const id = setInterval(() => setNow(new Date()), 1000)
    return () => clearInterval(id)
  }, [])
  return (
    <Card className="flex items-center gap-3">
      <Clock className="text-brand-forest" size={22} />
      <div>
        <p className="text-lg font-semibold tabular-nums text-slate-800">{now.toLocaleTimeString('en-IN')}</p>
        <p className="text-xs text-slate-400">{now.toLocaleDateString('en-IN', { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' })}</p>
      </div>
    </Card>
  )
}

function MetricCard({
  icon: Icon,
  label,
  queryKey,
  path,
}: {
  icon: typeof Users
  label: string
  queryKey: string
  path: string
}) {
  const { data, isLoading, isError } = useQuery({
    queryKey: [queryKey],
    queryFn: async () => (await apiClient.get<Page<unknown>>(path, { params: { size: 1 } })).data,
  })

  return (
    <Card className="flex items-center gap-3">
      <Icon className="text-brand-forest" size={22} />
      <div>
        <p className="text-2xl font-semibold text-slate-800">
          {isLoading ? '···' : isError ? '—' : data?.totalElements ?? 0}
        </p>
        <p className="text-xs text-slate-400">{label}</p>
      </div>
    </Card>
  )
}

export function DashboardPage() {
  const { roles, hasRole, me } = useAuth()
  const profileFirstName = me?.name?.trim().split(/\s+/)[0] ?? ''
  const firstName = profileFirstName.charAt(0).toLocaleUpperCase('en-IN') + profileFirstName.slice(1).toLocaleLowerCase('en-IN')
  const employmentCategory = useMyEmploymentCategory()
  const workspaceGroups = personalWorkspaceGroups(dashboardNavItemsForRoles(
    [...roles, ...((me?.roles ?? []) as typeof roles)], employmentCategory, me?.permissions ?? [],
  ))

  return (
    <div>
      <PageHeader title={firstName ? `Welcome, ${firstName}` : 'Welcome'} description="The Jute Corporation of India Limited - HRMS Portal" />

      {/* Metric widgets */}
      <div className="mb-6 grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <LiveClock />
        {hasRole('HR_ADMIN', 'SUPER_ADMIN') && (
          <MetricCard icon={Users} label="Employees on record" queryKey="metric-employees" path="/employees" />
        )}
        {hasRole('FINANCE_ADMIN', 'SUPER_ADMIN') && (
          <MetricCard icon={ScrollText} label="Payroll runs" queryKey="metric-payroll-runs" path="/payroll/runs" />
        )}
        {hasRole('SUPER_ADMIN') && (
          <MetricCard icon={ShieldCheck} label="Audit log entries" queryKey="metric-audit-logs" path="/audit-logs" />
        )}
        {!hasRole('HR_ADMIN', 'FINANCE_ADMIN', 'SUPER_ADMIN') && (
          <Card className="flex items-center gap-3">
            <CalendarDays className="text-brand-forest" size={22} />
            <div>
              <p className="text-sm font-medium text-slate-700">Have you punched in today?</p>
              <Link to="/attendance" className="text-xs text-brand-forest hover:underline">
                Go to Attendance →
              </Link>
            </div>
          </Card>
        )}
        <BirthdayWallCard />
      </div>

      <div className="grid items-start gap-6 xl:grid-cols-[minmax(0,1fr)_21rem]">
        <section>
          <h2 className="mb-4 text-base font-semibold text-slate-800">Personal Workspace</h2>
          <div className="space-y-5">
            {workspaceGroups.map((module) => (
              <section key={module.id} aria-labelledby={`workspace-${module.id}`} className={`rounded-xl border p-4 ${module.color}`}>
                <h3 id={`workspace-${module.id}`} className="mb-3 text-sm font-semibold">{module.label}</h3>
                <div className="grid auto-rows-fr grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-4">
                  {module.items.map((item) => (
                    <Link key={item.to} to={item.to} title={item.description ?? `Open ${item.label}`} className="group flex min-h-32 flex-col items-center justify-start gap-3 rounded-lg border border-white bg-white p-4 text-center shadow-sm transition hover:-translate-y-0.5 hover:shadow-md focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-current">
                      <span className={`flex h-11 w-11 shrink-0 items-center justify-center rounded-xl ${module.iconColor}`}><item.icon size={24} aria-hidden="true" /></span>
                      <span className="text-sm font-medium leading-5 text-slate-800">{item.label}</span>
                    </Link>
                  ))}
                </div>
              </section>
            ))}
          </div>
        </section>
        <aside className="xl:sticky xl:top-4">
          <HolidayCalendarCard />
        </aside>
      </div>
    </div>
  )
}
