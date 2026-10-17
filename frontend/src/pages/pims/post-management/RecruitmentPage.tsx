import { useState } from 'react'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { PostManagementLayout } from '../../../components/pims/PostManagementLayout'
import { Card, PageHeader, SecondaryButton } from '../../../components/common/ui'

/** Release 10 workforce surface. Permissions always come from /auth/me. */
export function RecruitmentPage() {
  const { me } = useAuth(); const [mode,setMode]=useState<'EXISTING_SEAT'|'NEW_SEAT'>('EXISTING_SEAT'); const [postId,setPostId]=useState(''); const [groupId,setGroupId]=useState(''); const [requestId,setRequestId]=useState(''); const [detail,setDetail]=useState(''); const [preview,setPreview]=useState<Record<string,unknown>|null>(null)
  const canCreate=me?.permissions.includes('RECRUITMENT_REQUISITION_CREATE') ?? false
  async function check(){ try { const p=await apiClient.get('/v1/recruitment/preview',{params:{postId:mode==='EXISTING_SEAT'?postId||undefined:undefined,groupId:mode==='NEW_SEAT'?groupId||undefined:undefined,businessDate:new Date().toISOString().slice(0,10)}}); setPreview(p.data) } catch { setPreview({eligible:false,reasonCode:'PREVIEW_UNAVAILABLE'}) } }
  async function create(){ try { const r=await apiClient.post('/v1/recruitment/requisitions',{mode,businessDate:new Date().toISOString().slice(0,10),postId:mode==='EXISTING_SEAT'?Number(postId):undefined,sanctionedGroupId:mode==='NEW_SEAT'?Number(groupId):undefined,postCreationRequestId:mode==='NEW_SEAT'?Number(requestId):undefined}); setDetail(`Draft ${r.data.requisition_number ?? 'created'}. Next action: submit for approval.`) } catch (e) { setDetail('The requisition was not created. Review the reason in the seat/capacity preview.') } }
  return <PostManagementLayout><PageHeader title="Recruitment & Appointment" description="Recruit vacant sanctioned seats or request a new seat within sanctioned capacity." />
    <Card><div className="flex gap-4 text-sm"><label><input type="radio" checked={mode==='EXISTING_SEAT'} onChange={()=>setMode('EXISTING_SEAT')} /> Existing vacant seat</label><label><input type="radio" checked={mode==='NEW_SEAT'} onChange={()=>setMode('NEW_SEAT')} /> New seat within capacity</label></div>
      <label className="mt-4 block text-sm font-medium">{mode==='EXISTING_SEAT'?'Post ID':'Sanctioned group ID'}<input className="ml-2 rounded border p-1" value={mode==='EXISTING_SEAT'?postId:groupId} onChange={e=>mode==='EXISTING_SEAT'?setPostId(e.target.value):setGroupId(e.target.value)} /></label>
      {mode==='NEW_SEAT'&&<label className="mt-2 block text-sm font-medium">Approved Post Management request ID<input className="ml-2 rounded border p-1" value={requestId} onChange={e=>setRequestId(e.target.value)} /></label>}
      <div className="mt-4 flex gap-2"><SecondaryButton onClick={check}>Preview eligibility</SecondaryButton>{canCreate&&<SecondaryButton onClick={create}>Create draft requisition</SecondaryButton>}</div>
      {preview&&<p className="mt-3 text-sm">{String(preview.eligible)?'Eligible':'Not eligible'}: {String(preview.reasonCode)}</p>}{detail&&<p className="mt-3 text-sm">{detail}</p>}
      {!canCreate&&<p className="mt-3 text-sm text-slate-500">You have read-only access. Ask an authorised HR maker to create or submit a requisition.</p>}
    </Card><Card className="mt-4"><h2 className="font-semibold">Workflow</h2><p className="mt-2 text-sm text-slate-600">Draft → submitted → approved → appointment → joining. Joining is performed through POST-07; timeline and failure reasons are retained immutably.</p></Card>
  </PostManagementLayout>
}
