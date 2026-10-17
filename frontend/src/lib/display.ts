/** Presentation only: never modifies authoritative person/family values. */
export function displayPerson(value: string | null | undefined): string {
  return value ? value.toLocaleUpperCase('en-IN') : '—'
}
