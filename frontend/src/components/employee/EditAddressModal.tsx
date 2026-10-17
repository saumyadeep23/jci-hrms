import { useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { Modal } from '../common/Modal'
import { ErrorState, PrimaryButton, SecondaryButton } from '../common/ui'
import { PincodeAddressFields, type AddressValue } from './PincodeAddressFields'
import type { EmployeeAddressRequest, EmployeeAddressResponse } from '../../types/api'

function addressValueFrom(address: EmployeeAddressResponse | null): AddressValue {
  return {
    addressLine: address?.addressLine1 ?? '',
    city: address?.city ?? '',
    state: address?.state ?? '',
    district: address?.district ?? '',
    pinCode: address?.pinCode ?? '',
  }
}

/**
 * ESS directly updates only Present/Correspondence Address. Permanent
 * Address must follow the governed change-request workflow.
 */
export function EditAddressModal({
  employeeId,
  presentAddress,
  permanentAddress: _permanentAddress,
  onClose,
}: {
  employeeId: number
  presentAddress: EmployeeAddressResponse | null
  permanentAddress: EmployeeAddressResponse | null
  onClose: () => void
}) {
  const queryClient = useQueryClient()

  const [present, setPresent] = useState<AddressValue>(() => addressValueFrom(presentAddress))
  const updateMutation = useMutation({
    mutationFn: async () => {
      const presentPayload: EmployeeAddressRequest = {
        addressType: 'PRESENT',
        addressLine1: present.addressLine,
        city: present.city,
        district: present.district,
        state: present.state,
        pinCode: present.pinCode,
      }
      await apiClient.put(`/v1/employees/${employeeId}/addresses`, presentPayload)
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['employee-addresses', employeeId] })
      onClose()
    },
  })

  return (
    <Modal title="Edit Present Address" onClose={onClose} maxWidthClassName="max-w-2xl">
      <form
        className="space-y-4"
        onSubmit={(e) => {
          e.preventDefault()
          updateMutation.mutate()
        }}
      >
        <div>
          <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">Present Address</p>
          <PincodeAddressFields value={present} onChange={(patch) => setPresent((prev) => ({ ...prev, ...patch }))} />
        </div>

        <p className="rounded-md bg-slate-50 p-3 text-sm text-slate-600">Permanent Address is protected and can be changed only through an approved request.</p>

        <div className="flex items-center justify-end gap-2 border-t border-slate-100 pt-3">
          <SecondaryButton type="button" onClick={onClose}>
            Cancel
          </SecondaryButton>
          <PrimaryButton type="submit" disabled={updateMutation.isPending}>
            Save Present Address
          </PrimaryButton>
        </div>

        {updateMutation.isError && <ErrorState message={describeApiError(updateMutation.error, 'Could not update the address.')} />}
      </form>
    </Modal>
  )
}
