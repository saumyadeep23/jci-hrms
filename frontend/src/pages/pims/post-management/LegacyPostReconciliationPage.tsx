import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router-dom'
import { apiClient } from '../../../api/client'
import { PostManagementLayout } from '../../../components/pims/PostManagementLayout'
import { Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton } from '../../../components/common/ui'
import type { Page, PostGroupUnmappedPostResponse } from '../../../types/api'

/** Read-only queue.  Mapping is deliberately submitted through the normal maker-checker request workflow. */
export function LegacyPostReconciliationPage() {
  const [asOf, setAsOf] = useState('')
  const queue = useQuery({
    queryKey: ['post-group-unmapped', asOf],
    queryFn: async () => (await apiClient.get<Page<PostGroupUnmappedPostResponse>>(
      '/v1/post-management/group-capacity/unmapped-posts', { params: { asOf: asOf || undefined, size: 100 } }
    )).data,
  })

  return <PostManagementLayout>
    <PageHeader title="Legacy Post Reconciliation"
      description="Active posts without an effective sanctioned-scale-group mapping. Mapping always requires a maker-checker identity-change request." />
    <Card className="mb-4 flex items-end gap-3">
      <label className="text-sm text-slate-600">Business date
        <input type="date" value={asOf} onChange={(e) => setAsOf(e.target.value)}
          className="ml-2 rounded border border-slate-300 px-2 py-1.5 text-sm" />
      </label>
      <span className="text-xs text-slate-500">Leave blank for today in IST.</span>
    </Card>
    <Card>
      {queue.isLoading && <LoadingState label="Loading unmapped posts..." />}
      {queue.isError && <ErrorState message="Could not load the reconciliation queue." />}
      {queue.data?.content.length === 0 && <EmptyState message="Every active post is mapped for the selected business date." />}
      {(queue.data?.content.length ?? 0) > 0 && <div className="overflow-x-auto">
        <table className="w-full min-w-[760px] text-sm">
          <thead><tr className="border-b text-left text-xs text-slate-500">
            <th className="p-2">Post</th><th className="p-2">Department</th><th className="p-2">Designation</th><th className="p-2">Status</th><th className="p-2" />
          </tr></thead>
          <tbody>{queue.data!.content.map((post) => <tr key={post.postId} className="border-b border-slate-100">
            <td className="p-2"><div>{post.title}</div><div className="font-mono text-xs text-slate-500">{post.businessPostCode ?? post.postNumber ?? post.legacyPostCode ?? '—'}</div></td>
            <td className="p-2">{post.departmentName}</td><td className="p-2">{post.designationTitle}</td><td className="p-2">{post.vacancyStatus}</td>
            <td className="p-2 text-right"><Link to={`/pims/post-management/requests?action=identity-change&postId=${post.postId}&title=${encodeURIComponent(post.title)}&departmentId=${post.departmentId}&designationId=${post.designationId}&roId=${post.roId ?? ''}&dpcId=${post.dpcId ?? ''}&grade=${encodeURIComponent(post.gradeSegment ?? '')}&code=${encodeURIComponent(post.businessPostCode ?? post.postNumber ?? post.legacyPostCode ?? '')}&vacancy=${post.vacancyStatus}`}><PrimaryButton className="py-1 text-xs">Start mapping request</PrimaryButton></Link></td>
          </tr>)}</tbody>
        </table>
      </div>}
    </Card>
  </PostManagementLayout>
}
