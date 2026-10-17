export interface OutstationDetailsValue {
  outstationIntent: boolean
  departureAt: string
  returnAt: string
  address: string
  contact: string
}

export function outstationComplete(value: OutstationDetailsValue): boolean {
  return !value.outstationIntent || Boolean(value.departureAt && value.returnAt && value.address.trim() && value.contact.trim())
}

export function outstationPayload(value: OutstationDetailsValue) {
  return {
    outstationIntent: value.outstationIntent,
    outstationDepartureAt: value.outstationIntent ? new Date(value.departureAt).toISOString() : null,
    outstationReturnAt: value.outstationIntent ? new Date(value.returnAt).toISOString() : null,
    outstationAddress: value.outstationIntent ? value.address.trim() : null,
    outstationContact: value.outstationIntent ? value.contact.trim() : null,
  }
}
