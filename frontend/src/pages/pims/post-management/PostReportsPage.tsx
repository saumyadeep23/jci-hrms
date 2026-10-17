import { useState } from 'react'
import { BarChart3, Download, FileText, Loader2, Snowflake, Users } from 'lucide-react'
import axios from 'axios'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { useToast } from '../../../components/common/ToastProvider'
import { PostManagementLayout } from '../../../components/pims/PostManagementLayout'
import { Card, PageHeader } from '../../../components/common/ui'

interface ReportDef {
  id: string
  label: string
  description: string
  icon: typeof BarChart3
  endpoint: string
  permissions: string[]
}

const REPORTS: ReportDef[] = [
  {
    id: 'vacancy',
    label: 'Vacancy Report',
    description: 'All vacant and frozen sanctioned seats with department and designation breakdown.',
    icon: Users,
    endpoint: '/v1/posts/reports/vacancy',
    permissions: ['POST_REPORT_VIEW'],
  },
  {
    id: 'frozen',
    label: 'Frozen Seat Report',
    description: 'All seats currently under audit hold with linked reconciliation request details.',
    icon: Snowflake,
    endpoint: '/v1/posts/reports/frozen',
    permissions: ['POST_REPORT_VIEW'],
  },
  {
    id: 'register',
    label: 'Post Register Export',
    description: 'Full sanctioned post register export (CSV).',
    icon: FileText,
    endpoint: '/v1/posts/reports/register',
    permissions: ['POST_REPORT_VIEW'],
  },
  {
    id: 'code-history',
    label: 'Code History Report',
    description: 'History of post code assignments: legacy → business code migration trail.',
    icon: BarChart3,
    endpoint: '/v1/posts/reports/code-history',
    permissions: ['POST_REPORT_VIEW'],
  },
  {
    id: 'reconciliation',
    label: 'Reconciliation Summary',
    description: 'Summary and status of all reconciliation and freeze requests.',
    icon: BarChart3,
    endpoint: '/v1/recon-requests/reports/summary',
    permissions: ['POST_REPORT_VIEW'],
  },
]

export function PostReportsPage() {
  const { me } = useAuth()
  const { show: showToast } = useToast()
  const perms = me?.permissions ?? []
  const [loadingId, setLoadingId] = useState<string | null>(null)

  async function downloadReport(report: ReportDef) {
    if (loadingId) return
    setLoadingId(report.id)
    try {
      const response = await apiClient.get(report.endpoint, { responseType: 'blob' })
      const url = window.URL.createObjectURL(new Blob([response.data as BlobPart]))
      const a = document.createElement('a')
      a.href = url
      a.download = `${report.label.toLowerCase().replace(/\s+/g, '-')}-${new Date().toISOString().slice(0, 10)}.csv`
      document.body.appendChild(a)
      a.click()
      window.URL.revokeObjectURL(url)
      document.body.removeChild(a)
      showToast({ tone: 'success', title: 'Download started', message: `${report.label} is downloading.` })
    } catch (err) {
      if (axios.isAxiosError(err) && err.response?.status === 404) {
        showToast({
          tone: 'error',
          title: 'Report unavailable',
          message: 'Report generation is currently unavailable. Please contact the administrator if this persists.',
        })
      } else if (axios.isAxiosError(err) && err.response?.status === 403) {
        showToast({
          tone: 'error',
          title: 'Access denied',
          message: `You do not have permission to download the ${report.label}.`,
        })
      } else {
        showToast({
          tone: 'error',
          title: 'Download failed',
          message: `Could not download ${report.label}. Please try again.`,
        })
      }
    } finally {
      setLoadingId(null)
    }
  }

  const visibleReports = REPORTS.filter((r) => r.permissions.some((p) => perms.includes(p)))

  return (
    <PostManagementLayout>
      <PageHeader
        title="Post Reports"
        description="Authorised reports — export only through backend endpoints. Backend must validate permissions independently."
      />

      {visibleReports.length === 0 && (
        <Card>
          <p className="text-sm text-slate-500">No reports are available with your current permissions.</p>
        </Card>
      )}

      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
        {visibleReports.map((report) => {
          const isLoading = loadingId === report.id
          return (
            <Card key={report.id} className="flex flex-col justify-between">
              <div className="mb-3">
                <div className="mb-2 flex items-center gap-2">
                  <span className="flex h-8 w-8 items-center justify-center rounded-md bg-brand-forest/10 text-brand-forest">
                    <report.icon size={16} />
                  </span>
                  <h3 className="text-sm font-semibold text-slate-700">{report.label}</h3>
                </div>
                <p className="text-xs text-slate-500">{report.description}</p>
              </div>
              <button
                type="button"
                onClick={() => downloadReport(report)}
                disabled={!!loadingId}
                className="flex items-center justify-center gap-2 rounded-md border border-slate-200 bg-white px-3 py-2 text-sm font-medium text-slate-700 hover:border-brand-forest/40 hover:text-brand-forest disabled:cursor-not-allowed disabled:opacity-50"
              >
                {isLoading ? (
                  <Loader2 size={14} className="animate-spin" />
                ) : (
                  <Download size={14} />
                )}
                {isLoading ? 'Generating…' : 'Download'}
              </button>
            </Card>
          )
        })}
      </div>

      <p className="mt-4 text-xs text-slate-400">
        Note: Report generation endpoints are authorised server-side. Displayed buttons reflect
        your frontend permissions, but the backend enforces POST_REPORT_VIEW independently on each
        request.
      </p>
    </PostManagementLayout>
  )
}
