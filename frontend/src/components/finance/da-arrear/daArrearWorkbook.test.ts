import { describe, it, expect } from 'vitest'
import { buildDaArrearWorkbook, type DaExportData } from './daArrearWorkbook'

function data(): DaExportData {
  return {
    batch: { id: 1, projectionCode: 'TEST-OCT', scaleType: 'IDA', oldDaRate: 55.7, newDaRate: 59.1, effectiveFrom: '2026-10-01', expectedDrawalMonth: 11, expectedDrawalYear: 2026 } as DaExportData['batch'],
    employees: [{ employeeId: 104, employeeCode: '2797', fullName: 'UDAYAN BRAHMACHARI', designation: 'SENIOR MANAGER', pensionScheme: 'CPF', totalMonthsCount: 1,
      totalGrossArrears: 2841.04, totalTransportArrear: 244.79, totalEmployeeCpfArrear: 340.92, totalEmployerJcpfArrear: 340.92,
      totalEmployeeNpsArrear: 0, totalEmployerNpsArrear: 284.10, totalLeaveEncashmentArrear: 1420.52, totalNetArrearPayable: 3920.64, totalEmployerCost: 5131.37,
      monthlyBreakups: [{ salMonth: 10, salYear: 2026, monthLabel: 'Oct 2026', totalDays: 31, paidDays: 31, actualBasicPay: 83560, oldDaRate: 55.7, newDaRate: 59.1,
        deltaDa: 2841.04, employeeCpfArrear: 340.92, employerJcpfArrear: 340.92, employeeNpsArrear: 0, employerNpsArrear: 284.1, netMonthlyArrear: 2500.12, employerCostMonthly: 3710.85, transportArrear: 244.79 }] }],
    salaryInputs: [{ employeeId: 104, salYear: 2026, salMonth: 10, transportMonthlyRate: 7200, transportPaid: 11210, transportRateSource: 'Historical salary Head 10' }],
    encashments: [{ employeeId: 104, applicationId: 34, paymentYear: 2026, paymentMonth: 10, basicApplied: 83560, encashedDays: 15, divisor: 30, originalPayment: 65051 }],
  }
}

describe('Detailed DA arrear Excel', () => {
  it('exports formula-based head calculations with transport rate, days and reconciling summary', async () => {
    const wb = await buildDaArrearWorkbook(data())
    const { Workbook } = await import('exceljs')
    const reopened = new Workbook()
    await reopened.xlsx.load(await wb.xlsx.writeBuffer())
    expect(reopened.worksheets.map(s => s.name)).toEqual(['Summary', 'Employee Calculation', 'EL Encashment'])
    const detail = reopened.getWorksheet('Employee Calculation')!
    expect(detail.getCell('L6').value).toBe(7200)
    expect(detail.getCell('U6').value).toMatchObject({ result: 15 })
    expect(detail.getCell('K6').value).toEqual({ formula: 'ROUND(G6*J6,2)', result: 2841.04 })
    expect(detail.getCell('P6').value).toMatchObject({ result: 244.79 })
    expect(detail.getCell('R6').value).toMatchObject({ result: 340.92 })
    expect(detail.getCell('T6').value).toMatchObject({ result: 284.1 })
    expect(detail.getCell('V6').value).toMatchObject({ result: 1420.52 })
    expect(reopened.getWorksheet('Summary')!.getCell('B7').value).toEqual({ formula: 'SUM(B4:B6)', result: 5131.37 })
    expect(reopened.getWorksheet('EL Encashment')!.getCell('G6').value).toBe(15)
    expect(reopened.getWorksheet('EL Encashment')!.getCell('M6').value).toMatchObject({ result: 1420.52 })
  })
  it('has no circular formula when there are no encashments', async () => {
    const d = data(); d.encashments = []; d.employees[0].totalLeaveEncashmentArrear = 0
    const wb = await buildDaArrearWorkbook(d)
    expect(wb.getWorksheet('EL Encashment')!.getCell('G6').value).toMatchObject({ formula: '0' })
    expect(wb.getWorksheet('Employee Calculation')!.getCell('U6').value).toMatchObject({ formula: '0' })
  })
  it('rejects stale drafts instead of exporting different statutory amounts', async () => {
    const d = data(); d.employees[0].monthlyBreakups[0].employerNpsArrear = 0
    await expect(buildDaArrearWorkbook(d)).rejects.toThrow('Rerun the simulation')
  })
})
