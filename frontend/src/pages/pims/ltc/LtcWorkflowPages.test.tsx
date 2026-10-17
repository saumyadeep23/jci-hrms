import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { beforeEach, describe, it, expect, vi } from 'vitest'
import { LtcPortalPage } from './LtcPortalPage'
import { LtcWorkbenchPage } from './LtcWorkbenchPage'

const state = vi.hoisted(() => ({
  me: { employeeCode: '2801', roles: ['USER'], permissions: ['LTC_APPLICATION_SUBMIT'] },
  get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn(),
}))
vi.mock('../../../auth/AuthContext', () => ({ useAuth: () => ({ me: state.me }) }))
vi.mock('../../../api/client', () => ({ apiClient: { get: state.get, post: state.post, put: state.put, delete: state.delete } }))

const employeeParticulars = {
  employeeId: 42, employeeCode: '2801', fullName: 'Test Employee', dateOfJoining: '2015-01-01',
  departmentCode: 'DEPT', departmentName: 'Finance', designationTitle: 'Section Officer',
  gradeScaleCode: 'GP-4600', employeeStatus: 'ACTIVE', mobile: '9999999999',
}
const context = {
  employee: employeeParticulars,
  homeTown: { resolvedHomeTown: 'Kolkata', homeTownSource: 'LTC_HOME_TOWN', resolvable: true },
  approvedTravellers: [{ dependentId: 7, name: 'Approved spouse', relationship: 'SPOUSE', dateOfBirth: '1990-01-01' }],
  leaveValidation: null,
  tadaEntitlement: { configurationState: 'UNRESOLVED', derivedFrom: 'Choose mode/category', resolvable: false },
  allMandatoryDataPresent: false,
  missingDataReasons: ['TA/DA entitlement not resolvable: Choose mode/category'],
}
const entitlements = { entries: [{ id: 1, entitlementType: 'HOME_TOWN', regime: 'ORDINARY', blockStartYear: 2026, blockEndYear: 2029, subBlockStartYear: 2026, subBlockEndYear: 2027, originalValidityStart: '2026-01-01', originalValidityEnd: '2027-12-31', carryForward: false, carryForwardValidityEnd: null, status: 'AVAILABLE' }] }
const application = {
  id: 3, applicationRef: 'LTC-APP/2026/000003', employeeCode: '2802', entitlementId: 1, ltcType: 'HOME_TOWN',
  status: 'RECOMMENDED', scrutinyRoute: 'NORMAL', travellersSnapshot: '[]', journeyFrom: 'Kolkata', journeyTo: 'Delhi',
  journeyStartDate: '2026-03-01', journeyEndDate: '2026-03-05', journeyMode: 'RAIL', travelCategory: 'CONVENTIONAL',
}

const show = (page: React.ReactNode) => render(<MemoryRouter>{page}</MemoryRouter>)

function defaultGet(url: string) {
  if (url.endsWith('/context')) return { data: context }
  if (url.endsWith('/entitlements')) return { data: entitlements }
  if (url.endsWith('/legs')) return { data: [] }
  if (url.endsWith('/sanctions')) return { data: [] }
  if (url.endsWith('/leaves')) return { data: [] }
  if (url.endsWith('/applications')) return { data: [] }
  return { data: [] }
}

beforeEach(() => {
  vi.clearAllMocks()
  state.me = { employeeCode: '2801', roles: ['USER'], permissions: ['LTC_APPLICATION_SUBMIT'] }
  state.get.mockImplementation(async (url: string) => defaultGet(url))
})

describe('LTC employee portal', () => {
  it('formats dates and person labels without changing authoritative values', async () => {
    show(<LtcPortalPage />)
    await screen.findAllByText('TEST EMPLOYEE');
    expect(screen.getByText('APPROVED SPOUSE')).toBeInTheDocument();
    expect(screen.getByText('01-01-2015')).toBeInTheDocument();
    expect(screen.getByText('01-01-2026 – 31-12-2027')).toBeInTheDocument();
    expect(screen.getByText('Finance')).toBeInTheDocument();
    expect(employeeParticulars.fullName).toBe('Test Employee');
    expect(employeeParticulars.dateOfJoining).toBe('2015-01-01');
    expect(context.approvedTravellers[0].name).toBe('Approved spouse');
  })

  it('defensively excludes unavailable and non-selectable entries', async () => {
    state.get.mockImplementation(async (url: string) => url.endsWith('/entitlements')
      ? { data: { entries: ['AVAILABLE','UNAVAILABLE','EXPIRED','CONSUMED','RESERVED'].map((status,i)=>({...entitlements.entries[0],id:i+1,status})) } }
      : defaultGet(url));
    show(<LtcPortalPage />);
    await screen.findAllByText('TEST EMPLOYEE');
    const select = screen.getByLabelText(/Block of years/) as HTMLSelectElement;
    expect(Array.from(select.options).map(o=>o.value)).toEqual(['','1']);
    expect(screen.queryByText('UNAVAILABLE')).not.toBeInTheDocument();
    expect(screen.getByText('AVAILABLE')).toBeInTheDocument();
  })

  it('shows a proper empty state when only unavailable entries exist', async () => {
    state.get.mockImplementation(async (url: string) => url.endsWith('/entitlements')
      ? { data: { entries: [{...entitlements.entries[0],status:'UNAVAILABLE'}] } } : defaultGet(url));
    show(<LtcPortalPage />);
    expect(await screen.findByText('No LTC entitlement is currently available.')).toBeInTheDocument();
    expect((screen.getByLabelText(/Block of years/) as HTMLSelectElement).options).toHaveLength(1);
  })

  it('formats extension, carry-forward and previous-sanction dates and mixed-case relationships', async () => {
    state.get.mockImplementation(async (url:string)=>{
      if(url.endsWith('/entitlements')) return {data:{entries:[{...entitlements.entries[0],carryForward:true,carryForwardValidityEnd:'2028-12-31',govtExtensionValidityEnd:'2029-06-30'}]}};
      if(url.endsWith('/context')) return {data:{...context,approvedTravellers:[{...context.approvedTravellers[0],relationship:'Spouse'}]}};
      if(url.endsWith('/sanctions')) return {data:[{id:1,blockStartYear:2026,blockEndYear:2029,journeyFrom:'Kolkata',journeyTo:'Delhi',journeyStartDate:'2026-03-01',journeyEndDate:'2026-03-05',sanctionReference:'LTC/1',sanctionedAt:'2026-02-01T10:00:00Z'}]};
      return defaultGet(url);
    });
    show(<LtcPortalPage />);
    expect(await screen.findByText(/carried forward to 31-12-2028/)).toHaveTextContent('extended to 30-06-2029');
    expect(screen.getByText(/Sanction LTC\/1 dated 01-02-2026/)).toHaveTextContent('01-03-2026 — 05-03-2026');
    expect(screen.getByLabelText(/APPROVED SPOUSE.*SPOUSE/)).toBeInTheDocument();
  })

  it('preserves remarks and ISO journey dates while automatically showing multiple resolved legs', async () => {
    const legs = [{ id: 1, applicationId: 3, sequenceNo: 1, fromPlace: 'Kolkata', toPlace: 'Delhi', journeyDate: '2026-03-01', journeyMode: 'RAIL', travelCategory: 'CONVENTIONAL', resolutionState: 'RESOLVED', resolvedClassLabel: 'AC First', resolvable: true },
      { id: 2, applicationId: 3, sequenceNo: 2, fromPlace: 'Delhi', toPlace: 'Mumbai', journeyDate: '2026-03-05', journeyMode: 'AIR', travelCategory: 'STANDARD', resolutionState: 'RESOLVED', resolvedClassLabel: 'Economy', resolvable: true }];
    state.get.mockImplementation(async (url:string)=> url.endsWith('/applications') ? {data:[{...application,status:'DRAFT'}]} : url.endsWith('/legs') ? {data:legs} : defaultGet(url));
    state.put.mockResolvedValue({data:{...application,status:'DRAFT'}});
    state.post.mockResolvedValue({data:legs});
    show(<LtcPortalPage />);
    fireEvent.click(await screen.findByRole('button',{name:'Edit'}));
    await screen.findByText('Economy');
    expect(screen.getByText('Leg 1')).toBeInTheDocument();
    expect(screen.getByText('Leg 2')).toBeInTheDocument();
    expect(screen.getAllByText('01-03-2026').length).toBeGreaterThan(0);
    expect(screen.queryByRole('button',{name:/Check Travel Entitlement/})).not.toBeInTheDocument();
    fireEvent.change(screen.getByLabelText('Remarks'),{target:{value:'My Mixed case remarks'}});
    fireEvent.click(screen.getByRole('button',{name:'Save corrections'}));
    await waitFor(()=>expect(state.put).toHaveBeenCalledWith(expect.any(String),expect.objectContaining({remarks:'My Mixed case remarks'})));
    fireEvent.change(screen.getByLabelText('From'),{target:{value:'Mumbai'}});
    fireEvent.change(screen.getByLabelText('To'),{target:{value:'Kolkata'}});
    fireEvent.change(screen.getByLabelText('Journey Date'),{target:{value:'2026-03-09'}});
    fireEvent.click(screen.getByRole('button',{name:'+ Add Journey Leg'}));
    await waitFor(()=>expect(state.post).toHaveBeenCalledWith(expect.stringContaining('/legs'),expect.objectContaining({journeyDate:'2026-03-09'})));
    expect(legs[0].journeyDate).toBe('2026-03-01');
  })

  it('loads entitlements, employee code and dashboard sections', async () => {
    show(<LtcPortalPage />)
    await screen.findByText('Current LTC Entitlement')
    expect(screen.getByText(/Employee Code: 2801/)).toBeInTheDocument()
    expect(state.get.mock.calls.every(([url]) => url.includes('/employee/2801/'))).toBe(true)
  })

  it('does not fetch data without self-service permission', () => {
    state.me.permissions = []
    show(<LtcPortalPage />)
    expect(screen.getByRole('alert')).toHaveTextContent('do not have access')
    expect(state.get).not.toHaveBeenCalled()
  })

  it('does not save without a selected block/entitlement', async () => {
    show(<LtcPortalPage />)
    await screen.findByText('Current LTC Entitlement')
    fireEvent.click(screen.getByRole('button', { name: 'Save draft' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Select an available block/entitlement')
    expect(state.post).not.toHaveBeenCalled()
  })

  it('creates a draft with the selected entitlement and traveller, then fetches its legs', async () => {
    state.post.mockResolvedValue({ data: { ...application, employeeCode: '2801', status: 'DRAFT', travellersSnapshot: '[]' } })
    show(<LtcPortalPage />)
    await screen.findByText('APPROVED SPOUSE')
    fireEvent.change(screen.getByLabelText(/Block of years/), { target: { value: '1' } })
    fireEvent.click(screen.getByLabelText(/APPROVED SPOUSE/))
    fireEvent.click(screen.getByRole('button', { name: 'Save draft' }))
    await waitFor(() => expect(state.post).toHaveBeenCalledWith(
      '/v1/ltc/portal/employee/2801/applications',
      expect.objectContaining({ entitlementId: 1, selectedTravellerIds: [7] })
    ))
    // After saving, the new draft's legs are fetched automatically.
    await waitFor(() => expect(state.get).toHaveBeenCalledWith(
      expect.stringContaining('/applications/3/legs')
    ))
  })

  it('renders a RETURNED application with a resubmit action after editing', async () => {
    state.get.mockImplementation(async (url: string) => {
      if (url.endsWith('/applications')) return { data: [{ ...application, status: 'RETURNED' }] }
      return defaultGet(url)
    })
    show(<LtcPortalPage />)
    fireEvent.click(await screen.findByRole('button', { name: 'Edit' }))
    expect(await screen.findByRole('button', { name: 'Resubmit to HR' })).toBeInTheDocument()
  })

  it('blocks submit until at least one journey leg exists and certification is checked', async () => {
    state.get.mockImplementation(async (url: string) => {
      if (url.endsWith('/applications')) return { data: [{ ...application, status: 'DRAFT', employeeCode: '2801' }] }
      return defaultGet(url)
    })
    show(<LtcPortalPage />)
    fireEvent.click(await screen.findByRole('button', { name: 'Edit' }))
    await screen.findByText(/Journey \/ Itinerary Details/)
    expect(screen.getByRole('button', { name: 'Submit to HR' })).toBeDisabled()
  })

  it('submits through the self-scoped API with an idempotency key once legs and certification are present', async () => {
    state.get.mockImplementation(async (url: string) => {
      if (url.endsWith('/applications')) return { data: [{ ...application, status: 'DRAFT', version: 2, employeeCode: '2801' }] }
      if (url.includes('/legs')) return { data: [{ id: 1, applicationId: 3, sequenceNo: 1, fromPlace: 'Kolkata', toPlace: 'Delhi', journeyDate: '2026-03-01', journeyMode: 'RAIL', travelCategory: 'CONVENTIONAL', resolutionState: 'RESOLVED', resolvedClassCode: 'AC1', resolvedClassLabel: 'AC First', resolvedPolicyCode: 'JCI_TADA_2017', resolvedPolicyVersion: 1, resolvable: true }] }
      return defaultGet(url)
    })
    state.post.mockResolvedValue({ data: {} })
    state.put.mockResolvedValue({ data: { ...application, status: 'DRAFT', version: 2, employeeCode: '2801' } })
    show(<LtcPortalPage />)
    fireEvent.click(await screen.findByRole('button', { name: 'Edit' }))
    await screen.findByText('AC First')
    fireEvent.click(screen.getByLabelText(/I certify that LTC/))
    fireEvent.click(screen.getByRole('button', { name: 'Submit to HR' }))
    await waitFor(() => expect(state.post).toHaveBeenCalledWith(
      '/v1/ltc/portal/employee/2801/applications/3/submit', null,
      { headers: { 'Idempotency-Key': 'LTC-PORTAL-3-DRAFT-2' } }
    ))
  })
})

describe('LTC HR workbench', () => {
  async function review(role: string, route = 'NORMAL', employee = '2802') {
    state.me = { employeeCode: '2801', roles: [role], permissions: ['LTC_APPLICATION_VIEW', 'LTC_APPLICATION_SCRUTINIZE', 'LTC_APPLICATION_SANCTION'] }
    state.get.mockImplementation(async (url: string) => {
      if (url.endsWith('/queue')) return { data: [{ ...application, scrutinyRoute: route, employeeCode: employee }] }
      return defaultGet(url)
    })
    show(<LtcWorkbenchPage />)
    fireEvent.click(await screen.findByRole('button', { name: /LTC-APP/ }))
    await screen.findByRole('region', { name: 'Application review' })
  }
  it('normal sanction is available to HR_ADMIN but not scrutiny officer', async () => { await review('HR_ADMIN'); expect(screen.getByRole('button', { name: 'Sanction LTC' })).toBeInTheDocument(); expect(screen.queryByRole('button', { name: 'Recommend' })).not.toBeInTheDocument() })
  it('HR_ADMIN_PERS cannot sanction the normal route', async () => { await review('HR_ADMIN_PERS'); expect(screen.queryByRole('button', { name: 'Sanction LTC' })).not.toBeInTheDocument() })
  it('allows the conflict HR_ADMIN route sanction to HR_ADMIN_PERS', async () => { await review('HR_ADMIN_PERS', 'CONFLICT_HR_ADMIN'); expect(screen.getByRole('button', { name: 'Sanction LTC' })).toBeInTheDocument() })
  it('blocks self-processing and implicit system admin authority', async () => { await review('SYSTEM_ADMIN', 'NORMAL', '2801'); expect(screen.getByText('You cannot process your own application.')).toBeInTheDocument(); expect(screen.queryByRole('button', { name: 'Sanction LTC' })).not.toBeInTheDocument() })
  it('requires rejection reason before sending action', async () => { await review('HR_ADMIN'); fireEvent.click(screen.getByRole('button', { name: 'Reject' })); expect(screen.getByRole('alert')).toHaveTextContent('reason is required'); expect(state.post).not.toHaveBeenCalled() })
  it('denies workbench without permission', () => { state.me.permissions = []; show(<LtcWorkbenchPage />); expect(screen.getByRole('alert')).toHaveTextContent('do not have access'); expect(state.get).not.toHaveBeenCalled() })
  it('invokes the existing sanction endpoint and locks the resulting view', async () => {
    await review('HR_ADMIN')
    state.post.mockResolvedValue({ data: { ...application, status: 'SANCTIONED' } })
    fireEvent.click(screen.getByRole('button', { name: 'Sanction LTC' }))
    await waitFor(() => expect(state.post).toHaveBeenCalledWith('/v1/ltc/workbench/applications/3/sanction', { reason: '' }))
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Sanction LTC' })).not.toBeInTheDocument())
  })
  it('shows PIMS and TA/DA source validation for HR review', async () => {
    state.me = { employeeCode: '2801', roles: ['HR_ADMIN'], permissions: ['LTC_APPLICATION_VIEW', 'LTC_APPLICATION_SANCTION'] }
    state.get.mockImplementation(async (url: string) => {
      if (url.endsWith('/queue')) return { data: [application] }
      return defaultGet(url)
    })
    show(<LtcWorkbenchPage />)
    fireEvent.click(await screen.findByRole('button', { name: /LTC-APP/ }))
    expect(await screen.findByLabelText('Pre-sanction source validation')).toHaveTextContent('Not yet available')
  })
  it('shows every journey leg with its own resolved entitlement for HR review', async () => {
    state.me = { employeeCode: '2801', roles: ['HR_ADMIN'], permissions: ['LTC_APPLICATION_VIEW', 'LTC_APPLICATION_SANCTION'] }
    state.get.mockImplementation(async (url: string) => {
      if (url.endsWith('/queue')) return { data: [application] }
      if (url.includes('/legs')) return {
        data: [
          { id: 1, applicationId: 3, sequenceNo: 1, fromPlace: 'Kolkata', toPlace: 'Delhi', journeyDate: '2026-03-01', journeyMode: 'AIR', travelCategory: 'STANDARD', resolutionState: 'RESOLVED', resolvedClassCode: 'ECO', resolvedClassLabel: 'Economy', resolvedPolicyCode: 'JCI_TADA_2017', resolvedPolicyVersion: 1, resolvable: true },
          { id: 2, applicationId: 3, sequenceNo: 2, fromPlace: 'Delhi', toPlace: 'Shimla', journeyDate: '2026-03-02', journeyMode: 'ROAD', travelCategory: 'STANDARD', resolutionState: 'UNRESOLVED', resolvedClassCode: null, resolvedClassLabel: null, resolvedPolicyCode: null, resolvedPolicyVersion: null, resolvable: false },
        ],
      }
      return defaultGet(url)
    })
    show(<LtcWorkbenchPage />)
    fireEvent.click(await screen.findByRole('button', { name: /LTC-APP/ }))
    expect(await screen.findByText('Economy')).toBeInTheDocument()
    expect(screen.getByText(/Unresolved/)).toBeInTheDocument()
    expect(screen.getByText(/One or more journey legs have no resolved TA\/DA entitlement/)).toBeInTheDocument()
  })
})
