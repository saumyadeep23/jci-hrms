import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { describeApiError } from '../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import { Modal } from '../../components/common/Modal'
import type { FamilyNomineeChangeRequestResponse, Page, PersonnelChangeRequestStatus, QualificationChangeRequestResponse } from '../../types/api'

type Kind = 'qualification' | 'family-nominee'; type Request = QualificationChangeRequestResponse | FamilyNomineeChangeRequestResponse
const endpoint = (kind: Kind) => kind === 'qualification' ? '/v1/hr/qualifications/change-requests' : '/v1/hr/family-nominees/change-requests'
const tone = (s: PersonnelChangeRequestStatus) => s === 'APPROVED' ? 'success' : s === 'REJECTED' ? 'danger' : s === 'PENDING' ? 'warning' : 'neutral'
const qualify = (q: any) => !q ? '—' : `${q.qualificationLevel?.replaceAll('_',' ') ?? ''} · ${q.degreeTitle ?? ''} · ${q.boardUniversity ?? ''} · ${q.passingYear ?? ''}`
const register = (x: any) => !x ? '—' : `${x.dependents?.length ?? 0} family member(s), ${x.pfNominees?.length ?? 0} PF nominee(s), ${x.gratuityNominees?.length ?? 0} gratuity nominee(s)`

/** Shared UI adapter only. Backend remains the source of RBAC, personnel scope, maker/checker, BOLA and audit enforcement. */
export function PersonnelChangeRequestPage({kind}:{kind:Kind}) {
 const {hasPermission}=useAuth(); const [status,setStatus]=useState<PersonnelChangeRequestStatus|'PENDING'>('PENDING'); const [id,setId]=useState<number|null>(null)
 const q=useQuery({queryKey:[kind,'personnel-queue',status],enabled:hasPermission('PERSONNEL_CHANGE_VIEW'),queryFn:async()=> (await apiClient.get<Page<Request>>(endpoint(kind),{params:{status,size:50}})).data})
 if(!hasPermission('PERSONNEL_CHANGE_VIEW')) return <ErrorState message="You do not have permission to view this personnel change queue." />
 const label=kind==='qualification'?'Qualification':'Family & Nominee'
 return <div><PageHeader title={`${label} Change Requests`} description="Review requests only within your authorised personnel scope."/><Card className="mb-4"><label>Status <select className="ml-2 border p-2" value={status} onChange={e=>setStatus(e.target.value as PersonnelChangeRequestStatus)}>{['PENDING','APPROVED','REJECTED','WITHDRAWN'].map(x=><option key={x}>{x}</option>)}</select></label></Card><Card>{q.isLoading&&<LoadingState/>}{q.isError&&<ErrorState message={describeApiError(q.error,'Could not load authorised request queue.')}/>} {q.data?.content.length===0&&<EmptyState message="No matching requests."/>}{q.data?.content.map(r=><div className="flex items-center justify-between border-b py-3 text-sm" key={r.id}><div><b>{r.requestNumber}</b> · {r.employeeName} <span className="text-slate-500">Employee ID {r.employeeId}</span>{kind==='qualification'&&<span className="ml-2">{(r as QualificationChangeRequestResponse).requestType}</span>}</div><div className="flex items-center gap-3"><Badge tone={tone(r.status)}>{r.status}</Badge><button className="text-brand-forest hover:underline" onClick={()=>setId(r.id)}>Review</button></div></div>)}</Card>{id!==null&&<Review kind={kind} id={id} close={()=>setId(null)}/>}</div>
}
function Review({kind,id,close}:{kind:Kind;id:number;close:()=>void}) {
 const {hasPermission}=useAuth(); const qc=useQueryClient(); const [remarks,setRemarks]=useState('');const [error,setError]=useState<string|null>(null)
 const d=useQuery({queryKey:[kind,'personnel-detail',id],queryFn:async()=> (await apiClient.get<Request>(`${endpoint(kind)}/${id}`)).data})
 const action=useMutation({mutationFn:async(a:'approve'|'reject')=>apiClient.post(`${endpoint(kind)}/${id}/${a}`,{remarks,expectedVersion:d.data!.version}),onSuccess:()=>{setRemarks('');qc.invalidateQueries({queryKey:[kind,'personnel-queue']});qc.invalidateQueries({queryKey:[kind,'personnel-detail',id]})},onError:e=>setError(describeApiError(e,'This request changed while you were reviewing it. The details were refreshed; verify them and retry.'))})
 const r=d.data; const current=kind==='qualification'?qualify((r as QualificationChangeRequestResponse)?.currentSnapshot):register((r as FamilyNomineeChangeRequestResponse)?.currentSnapshot); const proposed=kind==='qualification'?qualify((r as QualificationChangeRequestResponse)?.requestedPayload):register((r as FamilyNomineeChangeRequestResponse)?.requestedPayload)
 return <Modal title={r?`Request ${r.requestNumber}`:'Loading request...'} onClose={close} maxWidthClassName="max-w-2xl">{d.isLoading&&<LoadingState/>}{d.isError&&<ErrorState message="Could not load this in-scope request."/>}{r&&<div className="space-y-4 text-sm"><div className="grid grid-cols-2 gap-3"><div><small>Employee</small><p>{r.employeeName} · {r.employeeId}</p></div><div><small>Status</small><p><Badge tone={tone(r.status)}>{r.status}</Badge></p></div></div><div className="grid grid-cols-2 gap-3"><section className="rounded bg-slate-50 p-3"><small>Current (authoritative)</small><p>{current}</p></section><section className="rounded border border-amber-100 bg-amber-50 p-3"><small>Proposed</small><p>{proposed}</p></section></div><section className="rounded bg-slate-50 p-3"><small>Employee reason</small><p className="whitespace-pre-wrap">{r.reason}</p><small>Review metadata</small><p>{r.reviewRemarks||'No review remarks yet'}</p></section>{r.status==='PENDING'&&<div className="border-t pt-3"><label>Review remarks<textarea className="mt-1 w-full border p-2" value={remarks} onChange={e=>setRemarks(e.target.value)}/></label>{error&&<p className="text-red-700">{error}</p>}{hasPermission('PERSONNEL_CHANGE_APPROVE')&&<div className="mt-3 flex gap-2"><PrimaryButton disabled={action.isPending} onClick={()=>action.mutate('approve')}>Approve</PrimaryButton><SecondaryButton className="border-rose-200 text-rose-700" disabled={action.isPending} onClick={()=>action.mutate('reject')}>Reject</SecondaryButton></div>}</div>}</div>}</Modal>
}
export const QualificationChangeRequestAdminPage=()=> <PersonnelChangeRequestPage kind="qualification" />
export const FamilyNomineeChangeRequestAdminPage=()=> <PersonnelChangeRequestPage kind="family-nominee" />
