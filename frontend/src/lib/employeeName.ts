/**
 * Null-safe display of a person's name. Since V146 the middle and last names are optional, so the API can return null (or a blank) for them;
 * building a name with a template string or indexing `lastName[0]` would print "null"/"undefined" or throw. Use these helpers everywhere a
 * name is composed from its parts.
 */

type NamePart = string | null | undefined

const clean = (part: NamePart): string => (typeof part === 'string' ? part.trim().replace(/\s+/g, ' ') : '')

/** Trims each part, drops null/undefined/blank ones, and joins the rest with a single space. Never renders "null" or "undefined". */
export function formatEmployeeName(firstName: NamePart, middleName?: NamePart, lastName?: NamePart): string {
  return [clean(firstName), clean(middleName), clean(lastName)].filter(Boolean).join(' ')
}

/** First character (a full code point, so non-Latin names are not split) of a name part, upper-cased; '' when the part is missing. */
const initialOf = (part: NamePart): string => {
  const [first] = Array.from(clean(part))
  return first ? first.toLocaleUpperCase() : ''
}

/**
 * Avatar initials: first-name initial plus last-name initial when a last name exists, otherwise just the first-name initial.
 * Falls back to `fallback` ('?') when there is no usable name part at all, so it never throws and never yields "undefined".
 */
export function employeeInitials(firstName: NamePart, lastName?: NamePart, fallback = '?'): string {
  return initialOf(firstName) + initialOf(lastName) || fallback
}
