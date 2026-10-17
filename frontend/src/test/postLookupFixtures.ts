import type { EmployeeLookupResult, PostLookupResult } from '../types/api'

/** Test fixtures for the Post Management business selectors (synthetic data only). */
export const lookupPost = (over: Partial<PostLookupResult> = {}): PostLookupResult => ({
  id: 20,
  postNumber: '1000000004',
  businessPostCode: 'HO-IT-E3-004',
  legacyPostCode: 'LEG-IT-4',
  title: 'Manager (IT)',
  departmentName: 'IT',
  designationTitle: 'E3',
  vacancyStatus: 'VACANT',
  incumbent: null,
  ...over,
})

export const lookupEmployee = (over: Partial<EmployeeLookupResult> = {}): EmployeeLookupResult => ({
  id: 8,
  employeeCode: '2801',
  fullName: 'SAUMYADEEP GHOSH',
  designationTitle: 'Manager',
  currentPost: null,
  ...over,
})

export const pageOf = <T,>(items: T[], last = true) => ({
  content: items,
  totalElements: items.length,
  totalPages: 1,
  number: 0,
  size: 15,
  first: true,
  last,
})
