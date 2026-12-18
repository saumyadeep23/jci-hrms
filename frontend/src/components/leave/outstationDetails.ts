export interface OutstationDetailsValue {
  outstationIntent: boolean
  departureAt: string
  returnAt: string
  address: string
  contact: string
}

/** Forms also build preview payloads while fields are empty or being edited. */
function validInstant(value: string): string | null {
  if (!value.trim()) return null
  const date = new Date(value)
  return Number.isFinite(date.getTime()) ? date.toISOString() : null
}

export function outstationDateError(value: OutstationDetailsValue): string | null {
  if (!value.outstationIntent || !value.departureAt || !value.returnAt) return null
  const departure = validInstant(value.departureAt)
  const returned = validInstant(value.returnAt)
  if (!departure || !returned) return 'Enter valid departure and return dates and times.'
  return Date.parse(returned) <= Date.parse(departure) ? 'Return date and time must be after departure.' : null
}

export function outstationComplete(value: OutstationDetailsValue): boolean {
  return !value.outstationIntent || Boolean(
    validInstant(value.departureAt) && validInstant(value.returnAt)
    && !outstationDateError(value) && value.address.trim() && value.contact.trim(),
  )
}

export function outstationPayload(value: OutstationDetailsValue) {
  return {
    outstationIntent: value.outstationIntent,
    outstationDepartureAt: value.outstationIntent ? validInstant(value.departureAt) : null,
    outstationReturnAt: value.outstationIntent ? validInstant(value.returnAt) : null,
    outstationAddress: value.outstationIntent ? value.address.trim() : null,
    outstationContact: value.outstationIntent ? value.contact.trim() : null,
  }
}
