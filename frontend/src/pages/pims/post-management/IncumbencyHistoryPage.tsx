import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import axios from 'axios'
import { apiClient } from '../../../api/client'
import { PostManagementLayout } from '../../../components/pims/PostManagementLayout'
import {
  Badge,
  Card,
  EmptyState,
  ErrorState,
  LoadingState,
  PageHeader,
} from '../../../components/common/ui'
import { EmployeeCodeSelector } from '../../../components/pims/EmployeeCodeSelector'
import { PostBusinessSelector } from '../../../components/pims/PostBusinessSelector'
import { formatInstantIST } from '../../../lib/date'
import { formatEmployee, formatPostShort } from '../../../lib/postManagementLabels'
import type { EmployeeLookupResult, IncumbencyHistoryResponse, PostLookupResult } from '../../../types/api'

const ASSIGNMENT_LABEL: Record<string, string> = {
  SUBSTANTIVE: 'Substantive',
  ADDITIONAL_CHARGE: 'Additional Charge',
  ACTING: 'Acting',
  LOOK_AFTER: 'Look After',
}

type SearchMode = 'post' | 'employee'

export function IncumbencyHistoryPage() {
  const [searchMode, setSearchMode] = useState<SearchMode>('post')
  const [selectedPost, setSelectedPost] = useState<PostLookupResult | null>(null)
  const [selectedEmployee, setSelectedEmployee] = useState<EmployeeLookupResult | null>(null)

  // The API is keyed by internal id; it only ever receives the id of a record the user picked from a lookup.
  const subjectId = searchMode === 'post' ? selectedPost?.id : selectedEmployee?.id

  const query = useQuery({
    queryKey: ['incumbency-history', searchMode, subjectId],
    queryFn: () =>
      apiClient
        .get<IncumbencyHistoryResponse[]>(
          searchMode === 'post'
            ? `/v1/post-incumbency/by-post/${subjectId}`
            : `/v1/post-incumbency/by-employee/${subjectId}`
        )
        .then((r) => r.data),
    enabled: subjectId !== undefined,
  })

  const subjectNoun = searchMode === 'post' ? 'post' : 'employee'
  const subjectPhrase = searchMode === 'post' ? 'a post' : 'an employee'

  return (
    <PostManagementLayout>
      <PageHeader title="Posting History" />

      <Card className="mb-4 p-4">
        <div className="space-y-3">
          <div>
            <p className="block text-sm font-medium mb-1">Search By</p>
            <div className="flex gap-2" role="group" aria-label="Search by">
              <button
                type="button"
                aria-pressed={searchMode === 'post'}
                className={`px-3 py-1 rounded text-sm border ${searchMode === 'post' ? 'bg-brand-forest text-white border-brand-forest' : 'border-border text-secondary'}`}
                onClick={() => setSearchMode('post')}
              >
                Post
              </button>
              <button
                type="button"
                aria-pressed={searchMode === 'employee'}
                className={`px-3 py-1 rounded text-sm border ${searchMode === 'employee' ? 'bg-brand-forest text-white border-brand-forest' : 'border-border text-secondary'}`}
                onClick={() => setSearchMode('employee')}
              >
                Employee
              </button>
            </div>
          </div>
          <div className="max-w-2xl">
            {searchMode === 'post' ? (
              <PostBusinessSelector
                label="Post"
                purpose="HISTORY_POSTING"
                value={selectedPost}
                onChange={setSelectedPost}
              />
            ) : (
              <EmployeeCodeSelector
                label="Employee"
                purpose="HISTORY_POSTING"
                value={selectedEmployee}
                onChange={setSelectedEmployee}
              />
            )}
          </div>
        </div>
      </Card>

      {subjectId === undefined && (
        <EmptyState message={`Select ${subjectPhrase} to view the posting history.`} />
      )}
      {query.isLoading && <LoadingState />}
      {query.isError && (
        axios.isAxiosError(query.error) && query.error.response?.status === 404
          ? <EmptyState message={`No incumbency records found for this ${subjectNoun}.`} />
          : <ErrorState message="Failed to load incumbency history." retry={() => query.refetch()} />
      )}
      {query.isSuccess && query.data.length === 0 && subjectId !== undefined && (
        <EmptyState message={`No incumbency records found for this ${subjectNoun}.`} />
      )}

      {query.isSuccess && query.data.length > 0 && (
        <div className="space-y-2">
          {query.data.map((inc) => (
            <Card key={inc.id} className="p-3">
              <div className="flex items-start justify-between gap-2">
                <div className="flex-1">
                  <div className="flex items-center gap-2 flex-wrap">
                    <Badge tone={inc.active ? 'success' : 'neutral'}>
                      {inc.active ? 'Active' : 'Closed'}
                    </Badge>
                    <span className="text-sm font-medium">{ASSIGNMENT_LABEL[inc.assignmentType]}</span>
                    {inc.assignmentType === 'SUBSTANTIVE' && (
                      <span className="text-xs bg-blue-50 text-blue-700 rounded px-1">Substantive</span>
                    )}
                  </div>
                  <p className="text-sm mt-1 font-medium">
                    {formatPostShort({ title: inc.postTitle, businessPostCode: inc.businessPostCode, postCode: inc.postCode })}
                  </p>
                  <p className="text-sm text-secondary">{formatEmployee(inc.employeeCode, inc.employeeName)}</p>
                  <p className="text-xs text-secondary mt-0.5">
                    {inc.startDate} → {inc.endDate ?? 'present'}
                    {inc.orderReference && <> · {inc.orderReference}</>}
                  </p>
                  {inc.movementRequestNumber && (
                    <p className="text-xs text-secondary">Movement request: {inc.movementRequestNumber}</p>
                  )}
                  <p className="text-xs text-secondary">{formatInstantIST(inc.createdAt)}</p>
                </div>
              </div>
            </Card>
          ))}
        </div>
      )}
    </PostManagementLayout>
  )
}
