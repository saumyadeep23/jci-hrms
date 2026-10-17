import type { ReactNode } from 'react'
import { NavLink } from 'react-router-dom'
import {
  Activity,
  BarChart3,
  Building2,
  CheckSquare,
  FileText,
  History,
  LayoutDashboard,
  ListChecks,
  ListOrdered,
  Map,
  MoveRight,
  PieChart,
  ShieldCheck,
  Snowflake,
  Target,
  ClipboardList,
  TrendingUp,
  UserCheck,
  Users,
} from 'lucide-react'
import { useAuth } from '../../auth/AuthContext'
import { postManagementOrder } from './post-management-order'

interface TabDef {
  to: string
  label: string
  icon: typeof Building2
  permissions: string[]
}

const TABS: TabDef[] = [
  { to: '/pims/post-management', label: 'Dashboard', icon: LayoutDashboard, permissions: ['POST_MASTER_VIEW', 'POST_REQUEST_VIEW', 'POST_REQUEST_SUBMIT'] },
  { to: '/pims/post-management/register', label: 'Post Register', icon: ListChecks, permissions: ['POST_MASTER_VIEW'] },
  { to: '/pims/post-management/requests', label: 'Post Requests', icon: FileText, permissions: ['POST_REQUEST_SUBMIT', 'POST_REQUEST_VIEW'] },
  { to: '/pims/post-management/reconciliation', label: 'Reconciliation & Holds', icon: Snowflake, permissions: ['POST_REQUEST_SUBMIT', 'POST_REQUEST_VIEW', 'POST_FREEZE', 'POST_UNFREEZE'] },
  { to: '/pims/post-management/approvals', label: 'Approvals', icon: CheckSquare, permissions: ['POST_REQUEST_APPROVE'] },
  { to: '/pims/post-management/incumbency', label: 'Incumbency History', icon: Users, permissions: ['POST_MASTER_VIEW'] },
  { to: '/pims/post-management/audit', label: 'Audit Trail', icon: History, permissions: ['POST_MASTER_VIEW', 'POST_REPORT_VIEW'] },
  { to: '/pims/post-management/reports', label: 'Reports', icon: BarChart3, permissions: ['POST_REPORT_VIEW'] },
  { to: '/pims/post-management/roster-mapping', label: 'Roster Mapping', icon: Map, permissions: ['POST_ROSTER_VIEW', 'POST_ROSTER_SUBMIT', 'POST_ROSTER_APPROVE'] },
  { to: '/pims/post-management/roster-register', label: 'Roster Register', icon: ListChecks, permissions: ['POST_ROSTER_VIEW', 'POST_ROSTER_SUBMIT', 'POST_ROSTER_APPROVE'] },
  { to: '/pims/post-management/establishment', label: 'Establishment', icon: PieChart, permissions: ['POST_ROSTER_VIEW', 'POST_ROSTER_SUBMIT', 'POST_ROSTER_APPROVE'] },
  { to: '/pims/post-management/movement-requests', label: 'Movement Requests', icon: MoveRight, permissions: ['POST_MOVEMENT_VIEW', 'POST_MOVEMENT_SUBMIT', 'POST_MOVEMENT_APPROVE'] },
  { to: '/pims/post-management/incumbency-history', label: 'Posting History', icon: History, permissions: ['POST_MOVEMENT_VIEW', 'POST_MOVEMENT_SUBMIT', 'POST_MOVEMENT_APPROVE'] },
  { to: '/pims/post-management/authority', label: 'Authority Management', icon: ShieldCheck, permissions: ['POST_AUTHORITY_VIEW', 'POST_AUTHORITY_SUBMIT', 'POST_AUTHORITY_APPROVE'] },
  { to: '/pims/post-management/hierarchy-health', label: 'Hierarchy Health', icon: Activity, permissions: ['POST_REQUEST_VIEW'] },
  { to: '/pims/post-management/sanctioned-strength', label: 'Sanctioned Strength', icon: Target, permissions: ['POST_ESTABLISHMENT_VIEW', 'POST_ESTABLISHMENT_SUBMIT', 'POST_ESTABLISHMENT_APPROVE'] },
  { to: '/pims/post-management/legacy-reconciliation', label: 'Legacy Reconciliation', icon: ClipboardList, permissions: ['POST_ESTABLISHMENT_VIEW'] },
  { to: '/pims/post-management/rp-rules', label: 'R&P Rules', icon: TrendingUp, permissions: ['POST_RP_VIEW', 'POST_RP_SUBMIT', 'POST_RP_APPROVE'] },
  { to: '/pims/post-management/rp-eligibility', label: 'Eligibility & Vacancy', icon: UserCheck, permissions: ['POST_RP_VIEW'] },
  { to: '/pims/post-management/rp-cases', label: 'R&P Case Management', icon: ClipboardList, permissions: ['POST_RP_CASE_VIEW', 'POST_RP_CASE_CREATE', 'POST_RP_CASE_RECORD', 'POST_RP_CASE_APPROVE'] },
  { to: '/pims/post-management/recruitment', label: 'Recruitment', icon: Users, permissions: ['RECRUITMENT_REQUISITION_VIEW', 'RECRUITMENT_REQUISITION_CREATE'] },
  { to: '/pims/post-management/seniority-registers', label: 'Seniority Register', icon: ListOrdered, permissions: ['SENIORITY_VIEW', 'SENIORITY_PREPARE', 'SENIORITY_FINAL_APPROVE'] },
]

export function PostManagementLayout({ children }: { children: ReactNode }) {
  const { me } = useAuth()
  const userPermissions = me?.permissions ?? []

  const visibleTabs = TABS.filter((tab) =>
    tab.permissions.some((p) => userPermissions.includes(p))
  ).sort((a, b) => postManagementOrder(a.to) - postManagementOrder(b.to))

  return (
    <div>
      <div className="mb-6 flex items-center gap-2">
        <Building2 size={20} className="text-brand-forest" />
        <span className="text-sm font-semibold text-slate-700">Post Management</span>
      </div>

      <nav
        className="mb-6 flex flex-wrap gap-1 border-b border-slate-200 pb-0"
        aria-label="Post Management sections"
      >
        {visibleTabs.map((tab) => (
          <NavLink
            key={tab.to}
            to={tab.to}
            end={tab.to === '/pims/post-management'}
            className={({ isActive }) =>
              `flex items-center gap-1.5 rounded-t-md border-b-2 px-3 py-2 text-sm font-medium transition-colors ${
                isActive
                  ? 'border-brand-forest text-brand-forest'
                  : 'border-transparent text-slate-500 hover:text-slate-700'
              }`
            }
          >
            <tab.icon size={14} />
            {tab.label}
          </NavLink>
        ))}
      </nav>

      <div>{children}</div>
    </div>
  )
}
