import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useToast } from '../../components/common/ToastProvider'
import { describeApiError } from '../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton } from '../../components/common/ui'
import type { PaymentChannel, PaymentReadyItemResponse } from '../../types/api'

const SOURCE_LABELS: Record<string, string> = {
  CEA_REIMBURSEMENT: 'CEA / Hostel Subsidy',
  LEAVE_ENCASHMENT: 'Leave Encashment',
  TADA_REIMBURSEMENT: 'TA/DA Reimbursement',
  MEDICAL_REIMBURSEMENT: 'Medical Reimbursement',
}

/**
 * Employee Claims & Bill Workspace's payment-ready inbox - read-only aggregation across modules
 * that each already own their own HR-verify / Finance-approve lifecycle. CEA and Leave Encashment
 * already flow into a salary batch automatically (shown for visibility only, no action here).
 * TA/DA and Medical have no automated payment path, so HR Bill decides the channel here: an active
 * employee may go to the next salary batch or a supplementary bill; a payroll-inactive employee is
 * always forced to the supplementary bill. Never a claim-verification, claim-approval, or
 * disbursement-authorization action.
 */
export function PaymentReadyInboxPage() {
  const queryClient = useQueryClient()
  const { show } = useToast()
  const [selectedChannel, setSelectedChannel] = useState<Record<string, PaymentChannel>>({})

  const { data, isLoading, isError } = useQuery({
    queryKey: ['claims-bill-payment-ready'],
    queryFn: async () => (await apiClient.get<PaymentReadyItemResponse[]>('/v1/claims-bill/payment-ready')).data,
  })

  const pickupMutation = useMutation({
    mutationFn: async ({ item, channel }: { item: PaymentReadyItemResponse; channel: PaymentChannel }) => {
      const path = item.sourceType === 'TADA_REIMBURSEMENT' ? 'tada' : 'medical'
      return (await apiClient.post(`/v1/claims-bill/${path}/${item.sourceId}/pickup`, { paymentChannel: channel })).data
    },
    onSuccess: (_, { channel }) => {
      show({
        tone: 'success',
        message: channel === 'SALARY_BATCH'
          ? 'Included in the next salary batch for this employee.'
          : 'Supplementary bill prepared for Finance authorization.',
      })
      queryClient.invalidateQueries({ queryKey: ['claims-bill-payment-ready'] })
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not process this item.') }),
  })

  return (
    <div>
      <PageHeader
        title="Payment-Ready Inbox"
        description="Financially-approved items only. This page never verifies, approves, or disburses a claim."
      />

      {isLoading && <LoadingState />}
      {isError && <ErrorState message="Could not load payment-ready items." />}
      {data && data.length === 0 && <EmptyState message="Nothing is payment-ready right now." />}

      {data && data.length > 0 && (
        <Card>
          <table className="w-full text-sm">
            <thead className="border-b border-slate-100 text-left text-xs uppercase tracking-wide text-slate-500">
              <tr>
                <th className="py-2">Source</th>
                <th className="py-2">Employee</th>
                <th className="py-2 text-right">Amount</th>
                <th className="py-2">Reference</th>
                <th className="py-2">Status</th>
                <th className="py-2">Payment Channel</th>
              </tr>
            </thead>
            <tbody>
              {data.map((item) => {
                const key = `${item.sourceType}-${item.sourceId}`
                const decidable = item.sourceType === 'TADA_REIMBURSEMENT' || item.sourceType === 'MEDICAL_REIMBURSEMENT'
                const alreadyDecided = item.paymentChannel != null
                return (
                  <tr key={key} className="border-b border-slate-50">
                    <td className="py-2"><Badge tone="brand">{SOURCE_LABELS[item.sourceType] ?? item.sourceType}</Badge></td>
                    <td className="py-2">{item.employeeName} ({item.employeeCode})</td>
                    <td className="py-2 text-right tabular-nums">₹{item.amount.toFixed(2)}</td>
                    <td className="py-2">{item.reference ?? '-'}</td>
                    <td className="py-2 text-xs text-slate-500">{item.status}</td>
                    <td className="py-2 text-right">
                      {!decidable && (
                        <span className="text-xs text-slate-400">Auto-included in next salary batch</span>
                      )}
                      {decidable && alreadyDecided && (
                        <Badge tone="neutral">
                          {item.paymentChannel === 'SALARY_BATCH' ? 'Included in next salary batch' : 'Supplementary bill prepared'}
                        </Badge>
                      )}
                      {decidable && !alreadyDecided && !item.salaryBatchEligible && (
                        <div className="flex items-center justify-end gap-2">
                          <Badge tone="warning">Supplementary bill required (inactive employee)</Badge>
                          <PrimaryButton
                            className="px-3 py-1 text-xs"
                            disabled={pickupMutation.isPending}
                            onClick={() => pickupMutation.mutate({ item, channel: 'SUPPLEMENTARY_BILL' })}
                          >
                            Prepare Supplementary Bill
                          </PrimaryButton>
                        </div>
                      )}
                      {decidable && !alreadyDecided && item.salaryBatchEligible && (
                        <div className="flex items-center justify-end gap-2">
                          <select
                            value={selectedChannel[key] ?? 'SUPPLEMENTARY_BILL'}
                            onChange={(e) => setSelectedChannel({ ...selectedChannel, [key]: e.target.value as PaymentChannel })}
                            className="rounded-md border border-slate-300 px-2 py-1 text-xs"
                          >
                            <option value="SUPPLEMENTARY_BILL">Supplementary Bill</option>
                            <option value="SALARY_BATCH">Include in Salary Batch</option>
                          </select>
                          <PrimaryButton
                            className="px-3 py-1 text-xs"
                            disabled={pickupMutation.isPending}
                            onClick={() => pickupMutation.mutate({ item, channel: selectedChannel[key] ?? 'SUPPLEMENTARY_BILL' })}
                          >
                            Confirm
                          </PrimaryButton>
                        </div>
                      )}
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </Card>
      )}
    </div>
  )
}
