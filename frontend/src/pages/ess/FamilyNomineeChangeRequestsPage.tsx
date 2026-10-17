import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { EmployeeFamilyNomineesPanel } from '../../components/employee/EmployeeFamilyNomineesPanel'
import { Badge, Card, LoadingState, PageHeader } from '../../components/common/ui'
import type { EmployeeFamilyNomineeCompositeRequest, FamilyNomineeChangeRequestResponse } from '../../types/api'

export function FamilyNomineeChangeRequestsPage() {
 const {employeeId}=useAuth(); const qc=useQueryClient(); const [reason,setReason]=useState(''); const requests=useQuery({queryKey:['my-family-nominee-change-requests'],queryFn:async()=> (await apiClient.get<FamilyNomineeChangeRequestResponse[]>('/v1/ess/family-nominees/change-requests')).data})
 const submit=useMutation({mutationFn:async(payload:EmployeeFamilyNomineeCompositeRequest)=>apiClient.post('/v1/ess/family-nominees/change-requests',{payload,reason}),onSuccess:()=>{setReason('');qc.invalidateQueries({queryKey:['my-family-nominee-change-requests']})}})
 return <div className="space-y-5"><PageHeader title="Family & Nominee Register" description="Build a proposed full register below; it is submitted as one governed request and does not directly alter the authoritative record."/><Card><label className="block text-sm">Reason for change<textarea className="mt-1 w-full border p-2" value={reason} onChange={e=>setReason(e.target.value)} /></label></Card>{employeeId!==null&&<EmployeeFamilyNomineesPanel employeeId={employeeId} submitLabel="Submit composite request" onSubmitComposite={async payload=>{if(!reason.trim()) throw new Error('A reason is required'); return submit.mutateAsync(payload)}}/>}<Card><h2 className="mb-2 font-medium">My request history</h2>{requests.isLoading?<LoadingState/>:requests.data?.map(r=><div className="border-b py-2 text-sm" key={r.id}><Badge tone={r.status==='APPROVED'?'success':r.status==='REJECTED'?'danger':'warning'}>{r.status}</Badge> <span className="ml-2">{r.requestNumber} · {r.reason}</span>{r.reviewRemarks&&<span className="ml-2 text-slate-500">HR: {r.reviewRemarks}</span>}</div>)}</Card></div>
}
