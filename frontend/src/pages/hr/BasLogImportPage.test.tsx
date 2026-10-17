import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { BasLogImportPage } from './BasLogImportPage'

const show = vi.fn()
vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show }) }))

beforeEach(() => vi.clearAllMocks())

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

  it('does not require remarks or a manual time for a resolution that links to an existing approved record', async () => {
    mockApi({
      'GET /attendance/bas-log-import/batches': [],
      'GET /attendance/bas-log-import/rows': [pendingRow()],
      'POST /attendance/bas-log-import/pending/10/resolve': {},
    })
    const user = userEvent.setup()
    renderWithProviders(<BasLogImportPage />)
    await user.click(await screen.findByRole('button', { name: 'Resolve' }))
    const dialog = within(screen.getByRole('dialog'))
    await user.selectOptions(dialog.getByLabelText('Resolution'), 'Official duty (existing approved tour)')
    const resolveButton = dialog.getByRole('button', { name: 'Resolve BAS date' })
    expect(resolveButton).toBeEnabled()
    await user.click(resolveButton)
    await waitFor(() =>
      expect(apiClient.post).toHaveBeenCalledWith('/attendance/bas-log-import/pending/10/resolve', {
        resolutionType: 'OFFICIAL_DUTY',
        manualInTime: null,
        manualOutTime: null,
        remarks: null,
      }),
    )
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
})
