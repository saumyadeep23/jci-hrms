import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { useAuth } from '../../auth/AuthContext'
import { BasLogImportPage } from './BasLogImportPage'

const show = vi.fn()
vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show }) }))
vi.mock('../../auth/AuthContext', () => ({ useAuth: vi.fn() }))

const PREPARE_AND_APPROVE = ['BAS_IMPORT_VIEW', 'BAS_IMPORT_PREPARE', 'BAS_IMPORT_APPROVE']
const PREPARE_ONLY = ['BAS_IMPORT_VIEW', 'BAS_IMPORT_PREPARE']

function setPermissions(permissions: string[]) {
  vi.mocked(useAuth).mockReturnValue({ me: { permissions } } as unknown as ReturnType<typeof useAuth>)
}

beforeEach(() => {
  vi.clearAllMocks()
  setPermissions(PREPARE_AND_APPROVE)
})

type Row = Record<string, unknown>

const batch = (over: Row = {}): Row => ({
  id: 1,
  original_filename: 'bas-oct.xlsx',
  imported_at: '2026-10-01T10:00:00Z',
  importer: 'EMP-HR1',
  rows_read: 3,
  total_rows: 3,
  processed_rows: 3,
  punches_imported: 2,
  pending_dates: 1,
  skipped_rows: 0,
  status: 'COMPLETED',
  phase: 'DONE',
  error_message: null,
  ...over,
})

const pendingRow = (over: Row = {}): Row => ({
  id: 10,
  batch_id: 1,
  source_row_number: 2,
  paycode: 'EMP-1',
  employee_code: 'EMP-1',
  full_name: 'Jane Doe',
  attendance_date: '2026-09-15',
  original_filename: 'bas-oct.xlsx',
  status: 'PENDING_CLASSIFICATION',
  detail: 'No IN/OUT punch supplied by BAS',
  resolution_type: null,
  resolution_reference_id: null,
  resolution_remarks: null,
  resolved_by: null,
  resolved_at: null,
  ...over,
})

describe('BAS Log Import page', () => {
  it('shows the pending BAS date queue and resolves a row via a manual punch, requiring remarks first', async () => {
    mockApi({
      'GET /attendance/bas-log-import/batches': [],
      'GET /attendance/bas-log-import/rows': [pendingRow()],
      'POST /attendance/bas-log-import/pending/10/resolve': {},
    })
    const user = userEvent.setup()
    renderWithProviders(<BasLogImportPage />)

    expect(await screen.findByText('EMP-1')).toBeInTheDocument()
    expect(screen.getByText('No IN/OUT punch supplied by BAS')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Resolve' }))

    const dialog = within(screen.getByRole('dialog'))
    const resolveButton = dialog.getByRole('button', { name: 'Resolve BAS date' })
    expect(resolveButton).toBeDisabled() // Manual IN/OUT punch needs remarks AND a time

    await user.type(dialog.getByLabelText('Manual IN time'), '2026-09-15T09:30')
    expect(resolveButton).toBeDisabled() // still missing mandatory remarks
    await user.type(dialog.getByLabelText(/Remarks/), 'HR-witnessed manual entry, device offline')
    expect(resolveButton).toBeEnabled()

    await user.click(resolveButton)
    await waitFor(() =>
      expect(apiClient.post).toHaveBeenCalledWith('/attendance/bas-log-import/pending/10/resolve', {
        resolutionType: 'MANUAL_PUNCH',
        manualInTime: '2026-09-15T09:30',
        manualOutTime: null,
        remarks: 'HR-witnessed manual entry, device offline',
      }),
    )
    await waitFor(() => expect(show).toHaveBeenCalledWith(expect.objectContaining({ tone: 'success' })))
  })

  it('requires remarks and accepts an optional reference for HR official duty', async () => {
    mockApi({
      'GET /attendance/bas-log-import/batches': [],
      'GET /attendance/bas-log-import/rows': [pendingRow()],
      'POST /attendance/bas-log-import/pending/10/resolve': {},
    })
    const user = userEvent.setup()
    renderWithProviders(<BasLogImportPage />)
    await user.click(await screen.findByRole('button', { name: 'Resolve' }))
    const dialog = within(screen.getByRole('dialog'))
    await user.selectOptions(dialog.getByLabelText('Resolution'), 'Official duty (HR regularisation)')
    const resolveButton = dialog.getByRole('button', { name: 'Resolve BAS date' })
    expect(resolveButton).toBeDisabled()
    await user.type(dialog.getByLabelText(/Remarks/), 'Verified by HR')
    expect(resolveButton).toBeEnabled()
    await user.type(dialog.getByLabelText(/Approval\/order reference/), 'Office order 123 dated 15-09-2026')
    expect(resolveButton).toBeEnabled()
    await user.click(resolveButton)
    await waitFor(() =>
      expect(apiClient.post).toHaveBeenCalledWith('/attendance/bas-log-import/pending/10/resolve', {
        resolutionType: 'OFFICIAL_DUTY',
        manualInTime: null,
        manualOutTime: null,
        remarks: 'Verified by HR',
        approvalReference: 'Office order 123 dated 15-09-2026',
      }),
    )
  })

  it('submits HR official duty with remarks alone', async () => {
    mockApi({
      'GET /attendance/bas-log-import/batches': [],
      'GET /attendance/bas-log-import/rows': [pendingRow()],
      'POST /attendance/bas-log-import/pending/10/resolve': {},
    })
    const user = userEvent.setup()
    renderWithProviders(<BasLogImportPage />)
    await user.click(await screen.findByRole('button', { name: 'Resolve' }))
    const dialog = within(screen.getByRole('dialog'))
    await user.selectOptions(dialog.getByLabelText('Resolution'), 'Official duty (HR regularisation)')
    await user.type(dialog.getByLabelText(/Remarks/), 'On tour to Siliguri & Malda')
    await user.click(dialog.getByRole('button', { name: 'Resolve BAS date' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/attendance/bas-log-import/pending/10/resolve', {
      resolutionType: 'OFFICIAL_DUTY', manualInTime: null, manualOutTime: null, remarks: 'On tour to Siliguri & Malda',
    }))
  })

  it('switches to the Resolved tab and shows the resolution type, linked record and resolver', async () => {
    mockApi({
      'GET /attendance/bas-log-import/batches': [],
      'GET /attendance/bas-log-import/rows': (config?: { params?: Record<string, unknown> }) =>
        config?.params?.status === 'RESOLVED'
          ? [
              pendingRow({
                status: 'RESOLVED',
                resolution_type: 'CL',
                resolution_reference_id: 55,
                resolution_remarks: null,
                resolved_by: 'EMP-HR2',
                resolved_at: '2026-09-16T08:00:00Z',
              }),
            ]
          : [pendingRow()],
    })
    const user = userEvent.setup()
    renderWithProviders(<BasLogImportPage />)
    await screen.findByText('EMP-1')
    await user.click(screen.getByRole('button', { name: 'Resolved' }))
    const resolutionCell = await screen.findByText(/ref #55/)
    expect(resolutionCell).toHaveTextContent('Casual Leave')
    expect(screen.getByText(/EMP-HR2/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Resolve' })).not.toBeInTheDocument()
  })

  it('queues an uploaded workbook and polls progress through to completion', async () => {
    mockApi({
      'GET /attendance/bas-log-import/batches/7/progress': { ...batch({ id: 7 }), percentComplete: 100 },
      'GET /attendance/bas-log-import/batches': [],
      'GET /attendance/bas-log-import/rows': [],
      'POST /attendance/bas-log-import/upload': { batchId: 7, originalFilename: 'bas-oct.xlsx', rowsRead: 3 },
    })
    const user = userEvent.setup()
    renderWithProviders(<BasLogImportPage />)
    const file = new File(['x'], 'bas-oct.xlsx', { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' })
    await user.upload(screen.getByLabelText('BAS workbook file'), file)
    await user.click(screen.getByRole('button', { name: /Import logs/ }))

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/attendance/bas-log-import/upload', expect.anything()))
    expect(await screen.findByText(/Batch #7/)).toBeInTheDocument()
    expect(await screen.findByText(/COMPLETED/)).toBeInTheDocument()
    expect(screen.getByText(/2 punch\(es\) imported/)).toBeInTheDocument()
    expect(screen.getByText(/1 employee-date\(s\) pending classification/)).toBeInTheDocument()
  })

  it('expands a batch history row to show its skipped-row reasons', async () => {
    mockApi({
      'GET /attendance/bas-log-import/batches': [batch()],
      'GET /attendance/bas-log-import/rows': (config?: { params?: Record<string, unknown> }) =>
        config?.params?.status === 'SKIPPED' ? [{ id: 99, source_row_number: 5, paycode: 'XX', attendance_date: '2026-09-20', detail: 'Paycode XX is not an active HRMS employee' }] : [],
    })
    const user = userEvent.setup()
    renderWithProviders(<BasLogImportPage />)
    await screen.findByText('bas-oct.xlsx')
    await user.click(screen.getByRole('button', { name: /View skipped rows/ }))
    expect(await screen.findByText(/not an active HRMS employee/)).toBeInTheDocument()
  })

  it('records a standalone manual punch not tied to any pending row', async () => {
    mockApi({
      'GET /attendance/bas-log-import/batches': [],
      'GET /attendance/bas-log-import/rows': [],
      'POST /attendance/bas-log-import/manual-punch': {},
    })
    const user = userEvent.setup()
    renderWithProviders(<BasLogImportPage />)
    await user.type(screen.getByLabelText('Paycode'), 'EMP-2')
    await user.type(screen.getByLabelText('Punch date and time'), '2026-09-15T09:00')
    await user.click(screen.getByRole('button', { name: 'Record manual punch' }))
    await waitFor(() =>
      expect(apiClient.post).toHaveBeenCalledWith('/attendance/bas-log-import/manual-punch', {
        paycode: 'EMP-2',
        punchTime: '2026-09-15T09:00',
        punchType: 'IN',
        remarks: null,
      }),
    )
  })

  it('shows the review summary for a selected batch and blocks submit while rows are undecided', async () => {
    mockApi({
      // bas-log-import/batches/7/review-summary and /review are listed before the plain /batches
      // route because mockApi matches on the FIRST key whose path is a substring of the request
      // URL - the broad /batches key would otherwise shadow these more specific ones.
      'GET /attendance/bas-log-import/batches/7/review-summary': {
        new_punches: 2, replacement_candidates: 1, duplicates_ignored: 0, unmatched_rows: 0,
        incomplete_total: 1, incomplete_manual_correction: 0, incomplete_pending_classification: 0, incomplete_excluded: 0, incomplete_undecided: 1,
        manual_corrections: 0, affected_employees: 3, affected_days: 2,
      },
      'GET /attendance/bas-log-import/batches/7/review': [],
      'GET /attendance/bas-log-import/rows': [],
      'GET /attendance/bas-log-import/batches': [batch({ id: 7, workflow_status: 'VALIDATED' })],
      'POST /attendance/bas-log-import/batches/7/revalidate': {},
    })
    const user = userEvent.setup()
    renderWithProviders(<BasLogImportPage />)
    const batchSelect = screen.getByLabelText('Batch to review')
    await waitFor(() => expect(within(batchSelect).getByRole('option', { name: /bas-oct.xlsx/ })).toBeInTheDocument())
    await user.selectOptions(batchSelect, '7')
    expect(await screen.findByText(/1 still undecided/)).toBeInTheDocument()
    await user.click(screen.getByLabelText(/I have reviewed the summary/))
    expect(screen.getByRole('button', { name: 'Submit for approval' })).toBeDisabled()
  })

  it('requires a reason before saving a manual correction for an incomplete row', async () => {
    const incompleteRow = {
      id: 50, batch_id: 7, employee_code: 'EMP-3', full_name: 'A B', attendance_date: '2026-09-18',
      region: 'WB', location: 'HO', device_id: 'BAS-EXCEL', proposed_in_time: null, proposed_out_time: '2026-09-18T18:00:00Z',
      current_in_time: null, current_out_time: null, validation_status: 'INCOMPLETE', has_manual_correction: false, disposition: null, diff_reason: null,
    }
    mockApi({
      'GET /attendance/bas-log-import/batches/7/review-summary': { incomplete_undecided: 1 },
      'GET /attendance/bas-log-import/batches/7/review': [incompleteRow],
      'GET /attendance/bas-log-import/rows': [],
      'GET /attendance/bas-log-import/batches': [batch({ id: 7, workflow_status: 'VALIDATED' })],
      'POST /attendance/bas-log-import/batches/7/revalidate': {},
      'POST /attendance/bas-log-import/staged-rows/50/correction': {},
    })
    const user = userEvent.setup()
    renderWithProviders(<BasLogImportPage />)
    const batchSelect = screen.getByLabelText('Batch to review')
    await waitFor(() => expect(within(batchSelect).getByRole('option', { name: /bas-oct.xlsx/ })).toBeInTheDocument())
    await user.selectOptions(batchSelect, '7')
    await user.click(await screen.findByRole('button', { name: 'Add correction' }))
    const dialog = within(screen.getByRole('dialog'))
    const save = dialog.getByRole('button', { name: 'Save correction' })
    expect(dialog.getByLabelText('Attendance date')).toHaveValue('18-09-2026')
    expect(dialog.getByLabelText('Attendance date')).toHaveAttribute('readonly')
    expect(save).toBeDisabled()
    await user.type(dialog.getByLabelText(/Corrected IN time/), '09:00')
    expect(save).toBeDisabled() // still missing a reason
    await user.type(dialog.getByLabelText(/Reason/), 'Device offline, HR witnessed entry')
    expect(save).toBeEnabled()
    await user.click(save)
    await waitFor(() =>
      expect(apiClient.post).toHaveBeenCalledWith('/attendance/bas-log-import/staged-rows/50/correction', {
        correctionType: 'ADD_MISSING_IN',
        correctedValue: '2026-09-18T09:00',
        reason: 'Device offline, HR witnessed entry',
      }),
    )
  })

  it('selects incomplete rows and sends the selected set to pending classification in one auditable action', async () => {
    const incompleteRow = { id: 88, batch_id: 7, employee_code: 'EMP-8', full_name: 'Bulk User', attendance_date: '2026-09-18', location: 'HO', device_id: 'BAS-EXCEL', proposed_in_time: null, proposed_out_time: null, validation_status: 'INCOMPLETE', has_manual_correction: false, disposition: null }
    mockApi({
      'GET /attendance/bas-log-import/batches/7/review-summary': { incomplete_undecided: 1 },
      'GET /attendance/bas-log-import/batches/7/review': [incompleteRow], 'GET /attendance/bas-log-import/rows': [],
      'GET /attendance/bas-log-import/batches': [batch({ id: 7, workflow_status: 'VALIDATED' })], 'POST /attendance/bas-log-import/batches/7/revalidate': {},
      'POST /attendance/bas-log-import/staged-rows/bulk-disposition': { selected: 1, updated: 1, skipped: 0, skippedRows: [] },
    })
    const user = userEvent.setup(); renderWithProviders(<BasLogImportPage />)
    const batchSelect = screen.getByLabelText('Batch to review'); await waitFor(() => expect(within(batchSelect).getByRole('option', { name: /bas-oct.xlsx/ })).toBeInTheDocument()); await user.selectOptions(batchSelect, '7')
    await user.click(await screen.findByLabelText('Select all 1 displayed undecided incomplete row(s)'))
    await user.click(screen.getAllByRole('button', { name: 'Pending classification' })[0])
    const dialog = screen.getByRole('dialog'); await user.type(within(dialog).getByLabelText(/Reason/), 'Awaiting device-office verification')
    await user.click(within(dialog).getByRole('button', { name: 'Send to pending classification' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/attendance/bas-log-import/staged-rows/bulk-disposition', { rowIds: [88], disposition: 'PENDING_CLASSIFICATION', reason: 'Awaiting device-office verification' }))
  })

  it.each(['UNDER_REVIEW', 'SUBMITTED'])('offers undo only before submission (%s)', async (workflow_status) => {
    mockApi({
      'GET /attendance/bas-log-import/batches/7/review-summary': { incomplete_undecided: 0 },
      'GET /attendance/bas-log-import/batches/7/review': [
        { id: 88, validation_status: 'INCOMPLETE', disposition: 'PENDING_CLASSIFICATION' },
      ],
      'GET /attendance/bas-log-import/rows': [],
      'GET /attendance/bas-log-import/batches': [batch({ id: 7, workflow_status })],
      'POST /attendance/bas-log-import/batches/7/revalidate': {},
      'POST /attendance/bas-log-import/staged-rows/88/disposition': {},
    })
    const user = userEvent.setup()
    renderWithProviders(<BasLogImportPage />)
    const batchSelect = screen.getByLabelText('Batch to review')
    await within(batchSelect).findByRole('option', { name: /bas-oct.xlsx/ })
    await user.selectOptions(batchSelect, '7')
    await screen.findByText('PENDING_CLASSIFICATION')
    if (workflow_status === 'SUBMITTED') {
      expect(screen.queryByRole('button', { name: 'Undo decision' })).not.toBeInTheDocument()
      return
    }
    await user.click(screen.getByRole('button', { name: 'Undo decision' }))
    expect(apiClient.post).toHaveBeenCalledWith('/attendance/bas-log-import/staged-rows/88/disposition', {
      disposition: 'UNDECIDED', reason: null,
    })
  })

  it('captures both missing punches in one correction action', async () => {
    const blankRow = {
      id: 53, batch_id: 7, employee_code: 'EMP-6', full_name: 'G H', attendance_date: '2026-09-21',
      location: 'HO', device_id: 'BAS-EXCEL', proposed_in_time: null, proposed_out_time: null,
      current_in_time: null, current_out_time: null, validation_status: 'INCOMPLETE', has_manual_correction: false, disposition: null,
    }
    mockApi({
      'GET /attendance/bas-log-import/batches/7/review-summary': { incomplete_undecided: 1 },
      'GET /attendance/bas-log-import/batches/7/review': [blankRow],
      'GET /attendance/bas-log-import/rows': [],
      'GET /attendance/bas-log-import/batches': [batch({ id: 7, workflow_status: 'VALIDATED' })],
      'POST /attendance/bas-log-import/batches/7/revalidate': {},
      'POST /attendance/bas-log-import/staged-rows/53/both-missing-corrections': {},
    })
    const user = userEvent.setup()
    renderWithProviders(<BasLogImportPage />)
    const batchSelect = screen.getByLabelText('Batch to review')
    await waitFor(() => expect(within(batchSelect).getByRole('option', { name: /bas-oct.xlsx/ })).toBeInTheDocument())
    await user.selectOptions(batchSelect, '7')
    await user.click(await screen.findByRole('button', { name: 'Add correction' }))
    const dialog = within(screen.getByRole('dialog'))
    await user.type(dialog.getByLabelText('Corrected IN time'), '09:00')
    await user.type(dialog.getByLabelText('Corrected OUT time'), '18:00')
    await user.type(dialog.getByLabelText(/Reason/), 'Device was offline')
    await user.click(dialog.getByRole('button', { name: 'Save both corrections' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/attendance/bas-log-import/staged-rows/53/both-missing-corrections', {
      correctedInTime: '2026-09-21T09:00', correctedOutTime: '2026-09-21T18:00', reason: 'Device was offline',
    }))
  })

  it('allows an authorised preparer to override a BAS-supplied punch with an audited reason', async () => {
    const suppliedRow = {
      id: 51, batch_id: 7, employee_code: 'EMP-4', full_name: 'C D', attendance_date: '2026-09-19',
      location: 'HO', device_id: 'BAS-EXCEL', proposed_in_time: '2026-09-19T09:00:00Z', proposed_out_time: '2026-09-19T18:00:00Z',
      current_in_time: null, current_out_time: null, validation_status: 'VALID', has_manual_correction: false, disposition: null, diff_reason: null,
    }
    mockApi({
      'GET /attendance/bas-log-import/batches/7/review-summary': { incomplete_undecided: 0 },
      'GET /attendance/bas-log-import/batches/7/review': [suppliedRow],
      'GET /attendance/bas-log-import/rows': [],
      'GET /attendance/bas-log-import/batches': [batch({ id: 7, workflow_status: 'VALIDATED' })],
      'POST /attendance/bas-log-import/batches/7/revalidate': {},
      'POST /attendance/bas-log-import/staged-rows/51/correction': {},
    })
    const user = userEvent.setup()
    renderWithProviders(<BasLogImportPage />)
    const batchSelect = screen.getByLabelText('Batch to review')
    await waitFor(() => expect(within(batchSelect).getByRole('option', { name: /bas-oct.xlsx/ })).toBeInTheDocument())
    await user.selectOptions(batchSelect, '7')
    await user.click(await screen.findByRole('button', { name: 'Override BAS punch' }))
    const dialog = within(screen.getByRole('dialog'))
    await user.selectOptions(dialog.getByLabelText('Correction type'), 'OVERRIDE_OUT')
    await user.type(dialog.getByLabelText(/Corrected OUT time/), '18:30')
    await user.type(dialog.getByLabelText(/Reason/), 'Verified late device upload')
    await user.click(dialog.getByRole('button', { name: 'Save correction' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/attendance/bas-log-import/staged-rows/51/correction', {
      correctionType: 'OVERRIDE_OUT', correctedValue: '2026-09-19T18:30', reason: 'Verified late device upload',
    }))
  })

  it('shows approved leave and blocks a BAS punch override for that employee-date', async () => {
    const leaveRow = {
      id: 52, batch_id: 7, employee_code: 'EMP-5', full_name: 'E F', attendance_date: '2026-09-20',
      location: 'HO', device_id: 'BAS-EXCEL', proposed_in_time: '2026-09-20T09:00:00Z', proposed_out_time: '2026-09-20T18:00:00Z',
      current_in_time: null, current_out_time: null, validation_status: 'VALID', has_manual_correction: false, disposition: null,
      has_approved_leave: true, leave_type_code: 'EL', leave_type_name: 'Earned Leave', leave_session: 'FULL_DAY',
    }
    mockApi({
      'GET /attendance/bas-log-import/batches/7/review-summary': { incomplete_undecided: 0 },
      'GET /attendance/bas-log-import/batches/7/review': [leaveRow],
      'GET /attendance/bas-log-import/rows': [],
      'GET /attendance/bas-log-import/batches': [batch({ id: 7, workflow_status: 'VALIDATED' })],
      'POST /attendance/bas-log-import/batches/7/revalidate': {},
    })
    const user = userEvent.setup()
    renderWithProviders(<BasLogImportPage />)
    const batchSelect = screen.getByLabelText('Batch to review')
    await waitFor(() => expect(within(batchSelect).getByRole('option', { name: /bas-oct.xlsx/ })).toBeInTheDocument())
    await user.selectOptions(batchSelect, '7')
    expect(await screen.findByText(/EL — Earned Leave/)).toBeInTheDocument()
    expect(screen.getByText('Protected by approved leave - automatically skipped')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Override BAS punch' })).not.toBeInTheDocument()
  })

  it('hides approve and reject for a preparer without BAS_IMPORT_APPROVE, but still allows cancel', async () => {
    setPermissions(PREPARE_ONLY)
    mockApi({
      'GET /attendance/bas-log-import/batches/7/review-summary': { incomplete_undecided: 0 },
      'GET /attendance/bas-log-import/batches/7/review': [],
      'GET /attendance/bas-log-import/rows': [],
      'GET /attendance/bas-log-import/batches': [batch({ id: 7, workflow_status: 'SUBMITTED' })],
    })
    const user = userEvent.setup()
    renderWithProviders(<BasLogImportPage />)
    const batchSelect = screen.getByLabelText('Batch to review')
    await waitFor(() => expect(within(batchSelect).getByRole('option', { name: /bas-oct.xlsx/ })).toBeInTheDocument())
    await user.selectOptions(batchSelect, '7')
    await screen.findByText(/still undecided/)
    expect(screen.queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Reject' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Cancel batch' })).toBeInTheDocument()
  })

  it('requires the typed confirmation phrase before rolling back an applied batch', async () => {
    mockApi({
      'GET /attendance/bas-log-import/batches/7/review-summary': { incomplete_undecided: 0 },
      'GET /attendance/bas-log-import/batches/7/review': [],
      'GET /attendance/bas-log-import/rows': [],
      'GET /attendance/bas-log-import/batches': [batch({ id: 7, workflow_status: 'APPLIED' })],
      'POST /attendance/bas-log-import/batches/7/rollback': {},
    })
    const user = userEvent.setup()
    renderWithProviders(<BasLogImportPage />)
    const batchSelect = screen.getByLabelText('Batch to review')
    await waitFor(() => expect(within(batchSelect).getByRole('option', { name: /bas-oct.xlsx/ })).toBeInTheDocument())
    await user.selectOptions(batchSelect, '7')
    await user.click(await screen.findByRole('button', { name: 'Roll back' }))
    const dialog = within(screen.getByRole('dialog'))
    const confirmButton = dialog.getByRole('button', { name: 'Roll back' })
    expect(confirmButton).toBeDisabled()
    await user.type(dialog.getByLabelText(/Reason/), 'Wrong file applied')
    expect(confirmButton).toBeDisabled()
    await user.type(dialog.getByLabelText(/Type/), 'ROLLBACK BAS APPLY')
    expect(confirmButton).toBeEnabled()
    await user.click(confirmButton)
    await waitFor(() =>
      expect(apiClient.post).toHaveBeenCalledWith('/attendance/bas-log-import/batches/7/rollback', {
        reason: 'Wrong file applied',
        confirmation: 'ROLLBACK BAS APPLY',
      }),
    )
  })
})
