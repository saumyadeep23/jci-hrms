import type { IdaProjectionEmployeeResponse, IdaProjectionSummaryResponse } from '../../../types/api'

export interface DaExportData {
  batch: IdaProjectionSummaryResponse
  employees: IdaProjectionEmployeeResponse[]
  salaryInputs: { employeeId: number; salYear: number; salMonth: number; transportMonthlyRate: number | null; transportPaid: number; transportRateSource: string }[]
  encashments: { employeeId: number; applicationId: number; paymentYear: number; paymentMonth: number; basicApplied: number; encashedDays: number; divisor: number; originalPayment: number }[]
}
const round = (n: number) => Math.round((n + Number.EPSILON) * 100) / 100
const period = (y: number, m: number) => `${y}-${String(m).padStart(2, '0')}`

export async function buildDaArrearWorkbook(data: DaExportData, selectedIds?: number[]) {
  const { Workbook } = await import('exceljs')
  const wb = new Workbook()
  wb.creator = 'JCI HRMS'
  wb.calcProperties.fullCalcOnLoad = true
  const summary = wb.addWorksheet('Summary')
  const detail = wb.addWorksheet('Employee Calculation')
  const encash = wb.addWorksheet('EL Encashment')
  const employees = data.employees.filter(e => !selectedIds || selectedIds.includes(e.employeeId))
    .sort((a, b) => a.employeeCode.localeCompare(b.employeeCode, 'en', { numeric: true }))
  const ids = new Set(employees.map(e => e.employeeId))
  const currency = '#,##0.00;[Red](#,##0.00);"-"'
  const money = (sheet: typeof summary, cols: string[]) => cols.forEach(c => { sheet.getColumn(c).numFmt = currency })
  const title = (sheet: typeof summary, text: string, note: string, headers: string[]) => {
    sheet.addRow([text]); sheet.addRow([`Projection ${data.batch.projectionCode} | Effective ${data.batch.effectiveFrom} | Drawal ${period(data.batch.expectedDrawalYear, data.batch.expectedDrawalMonth)}`])
    sheet.addRow([note]); sheet.addRow([]); sheet.addRow(headers)
    sheet.views = [{ state: 'frozen', xSplit: 3, ySplit: 5 }]
    sheet.mergeCells(1, 1, 1, Math.min(headers.length, 9))
    sheet.mergeCells(2, 1, 2, Math.min(headers.length, 9))
    sheet.mergeCells(3, 1, 3, Math.min(headers.length, 9))
    sheet.getRow(2).height = 32
    sheet.getRow(3).height = 44
    sheet.getCell('A2').alignment = { wrapText: true, vertical: 'middle' }
    sheet.getCell('A3').alignment = { wrapText: true, vertical: 'middle' }
    sheet.getRow(1).font = { size: 16, bold: true, color: { argb: 'FF14532D' } }
    sheet.getRow(5).height = 44
    sheet.getRow(5).eachCell(c => { c.font = { bold: true, color: { argb: 'FFFFFFFF' } }; c.fill = { type: 'pattern', pattern: 'solid', fgColor: { argb: 'FF14532D' } }; c.alignment = { wrapText: true, vertical: 'middle' } })
    sheet.columns.forEach((c, i) => { c.width = i === 1 || i === 2 ? 30 : 18 })
    sheet.pageSetup = { orientation: 'landscape', fitToPage: true, fitToWidth: 1, fitToHeight: 0 }
  }
  title(encash, 'EL Encashment DA Arrear', 'Eligible paid salary months only. Basic × DA difference × encashed days / divisor. Historical external approvals included.',
    ['Emp. Code', 'Full Name', 'Designation', 'Application', 'Payment Month', 'Basic Applied', 'EL Days Encashed', 'Divisor', 'Old DA %', 'New DA %', 'Difference %', 'Original Payment', 'Encashment DA Arrear'])
  const encResults = new Map<string, { days: number; arrear: number }>()
  for (const input of data.encashments.filter(x => ids.has(x.employeeId)).sort((a, b) => {
    const ea = employees.find(e => e.employeeId === a.employeeId)!
    const eb = employees.find(e => e.employeeId === b.employeeId)!
    return ea.employeeCode.localeCompare(eb.employeeCode, 'en', { numeric: true }) || a.paymentYear - b.paymentYear || a.paymentMonth - b.paymentMonth
  })) {
    const e = employees.find(e => e.employeeId === input.employeeId)!
    const oldRate = data.batch.oldDaRate / 100, newRate = data.batch.newDaRate / 100, diff = newRate - oldRate
    const result = round(input.basicApplied * diff * input.encashedDays / input.divisor)
    const r = encash.rowCount + 1
    encash.addRow([e.employeeCode, e.fullName, e.designation ?? '', input.applicationId, period(input.paymentYear, input.paymentMonth), input.basicApplied,
      input.encashedDays, input.divisor, oldRate, newRate, { formula: `J${r}-I${r}`, result: diff }, input.originalPayment,
      { formula: `ROUND(F${r}*K${r}*G${r}/H${r},2)`, result }])
    const key = `${e.employeeId}:${period(input.paymentYear, input.paymentMonth)}`
    const prev = encResults.get(key) ?? { days: 0, arrear: 0 }
    encResults.set(key, { days: prev.days + input.encashedDays, arrear: round(prev.arrear + result) })
  }
  const encLast = Math.max(encash.rowCount, 6)
  const encTotal = encash.rowCount + 1
  encash.addRow(['TOTAL', '', '', '', '', '', { formula: encTotal === 6 ? '0' : `SUM(G6:G${encLast})`, result: [...encResults.values()].reduce((s, x) => s + x.days, 0) }, '', '', '', '', '', { formula: encTotal === 6 ? '0' : `SUM(M6:M${encTotal - 1})`, result: round([...encResults.values()].reduce((s, x) => s + x.arrear, 0)) }])
  // Do not use the total row in SUMIFS ranges.
  const encEnd = Math.max(encTotal - 1, 5)
  const sumIf = (col: string, code: string, month?: string) => encEnd < 6 ? '0' : `SUMIFS('EL Encashment'!${col}$6:${col}$${encEnd},'EL Encashment'!A$6:A$${encEnd},${code}${month ? `,'EL Encashment'!E$6:E$${encEnd},${month}` : ''})`
  title(detail, 'Employee-wise Head Calculation', 'Earned basic is not prorated again. Transport slab is the monthly master rate; earned transport base comes from transport paid / (1 + old DA). Transport eligible days are inferred, rounded whole days.',
    ['Emp. Code', 'Full Name', 'Designation', 'Salary Month', 'Calendar Days', 'Paid Days', 'Basic Paid', 'Old DA %', 'New DA %', 'Difference %', 'DA Arrear', 'Monthly Transport Base Rate', 'Transport Paid', 'Earned Transport Base', 'Transport Eligible Days', 'Transport Arrear', 'JCPF Rate', 'JCPF Arrear', 'Employer NPS Rate', 'Employer NPS Arrear', 'EL Days Encashed', 'EL Encashment Arrear', 'Allowance Arrear', 'Statutory Arrear', 'Total', 'Transport Source'])
  const totals = new Map<number, number[]>()
  for (const e of employees) {
    const sums = [0, 0, 0, 0, 0]
    const months = [...e.monthlyBreakups].sort((a, b) => a.salYear - b.salYear || a.salMonth - b.salMonth)
    for (const m of months) {
      const input = data.salaryInputs.find(x => x.employeeId === e.employeeId && x.salYear === m.salYear && x.salMonth === m.salMonth)
      if (!input) throw new Error('Calculation inputs missing. Rerun the simulation before exporting.')
      const r = detail.rowCount + 1, month = period(m.salYear, m.salMonth)
      const oldRate = m.oldDaRate / 100, newRate = m.newDaRate / 100, diff = newRate - oldRate
      const da = round(m.actualBasicPay * diff), base = input.transportPaid / (1 + oldRate)
      const ta = round(base * diff), jcpf = round(da * .12), nps = round(da * .10)
      const enc = encResults.get(`${e.employeeId}:${month}`) ?? { days: 0, arrear: 0 }
      const eligible = input.transportMonthlyRate ? Math.round(base / input.transportMonthlyRate * m.totalDays) : ''
      const allowance = round(da + ta), statutory = round(jcpf + nps), total = round(allowance + statutory + enc.arrear)
      if ([da - m.deltaDa, ta - m.transportArrear, jcpf - m.employerJcpfArrear, nps - m.employerNpsArrear].some(x => Math.abs(x) > .011))
        throw new Error('This draft uses older calculation rules. Rerun the simulation before exporting.')
      detail.addRow([e.employeeCode, e.fullName, e.designation ?? '', month, m.totalDays, m.paidDays, m.actualBasicPay, oldRate, newRate,
        { formula: `I${r}-H${r}`, result: diff }, { formula: `ROUND(G${r}*J${r},2)`, result: da }, input.transportMonthlyRate, input.transportPaid,
        { formula: `M${r}/(1+H${r})`, result: base }, { formula: `IF(L${r}>0,ROUND(N${r}/L${r}*E${r},0),"")`, result: eligible },
        { formula: `ROUND(N${r}*J${r},2)`, result: ta }, .12, { formula: `ROUND(K${r}*Q${r},2)`, result: jcpf }, .10,
        { formula: `ROUND(K${r}*S${r},2)`, result: nps }, { formula: sumIf('G', `A${r}`, `D${r}`), result: enc.days },
        { formula: sumIf('M', `A${r}`, `D${r}`), result: enc.arrear }, { formula: `K${r}+P${r}`, result: allowance },
        { formula: `R${r}+T${r}`, result: statutory }, { formula: `W${r}+X${r}+V${r}`, result: total }, input.transportRateSource])
      ;[da, ta, jcpf, nps, enc.arrear].forEach((v, i) => { sums[i] = round(sums[i] + v) })
    }
    if (Math.abs(sums[4] - e.totalLeaveEncashmentArrear) > .011) throw new Error('Encashment details do not reconcile. Rerun the simulation before exporting.')
    totals.set(e.employeeId, sums)
  }
  const detailLast = detail.rowCount
  const grand = [0, 0, 0, 0, 0]
  title(summary, 'DA Revision — Employer Financial Involvement', `${employees.length} employees exported. Amounts in INR. Calculations and payment-month evidence are in the supporting sheets.`,
    ['Emp. Code', 'Full Name', 'Designation', 'DA Arrear', 'Transport Arrear', 'JCPF', 'Employer NPS', 'EL Encashment', 'Total'])
  // Summary totals above the employee list.
  summary.spliceRows(4, 0, ['Allowance Arrear (DA + TA)'], ['Statutory Arrear (JCPF + J_NPS)'], ['Encashment'], ['Total'], [])
  for (let r = 4; r <= 7; r++) summary.getRow(r).eachCell(c => { c.font = { bold: true, color: { argb: 'FF14532D' } }; c.fill = { type: 'pattern', pattern: 'solid', fgColor: { argb: 'FFF0F7F3' } } })
  const headers = summary.getRow(10)
  headers.eachCell(c => { c.font = { bold: true, color: { argb: 'FFFFFFFF' } }; c.fill = { type: 'pattern', pattern: 'solid', fgColor: { argb: 'FF14532D' } }; c.alignment = { wrapText: true } })
  summary.views = [{ state: 'frozen', xSplit: 3, ySplit: 10 }]
  for (const e of employees) {
    const v = totals.get(e.employeeId)!, r = summary.rowCount + 1
    const sumCol = (c: string) => detailLast < 6 ? '0' : `SUMIF('Employee Calculation'!A$6:A$${detailLast},A${r},'Employee Calculation'!${c}$6:${c}$${detailLast})`
    summary.addRow([e.employeeCode, e.fullName, e.designation ?? '', ...['K', 'P', 'R', 'T', 'V'].map((c, i) => ({ formula: sumCol(c), result: v[i] })), { formula: `SUM(D${r}:H${r})`, result: round(v.reduce((a, b) => a + b, 0)) }])
    v.forEach((x, i) => { grand[i] = round(grand[i] + x) })
  }
  const sumLast = summary.rowCount
  const sheetSum = (c: string) => sumLast < 11 ? '0' : `SUM(${c}11:${c}${sumLast})`
  summary.getCell('B4').value = { formula: `${sheetSum('D')}+${sheetSum('E')}`, result: round(grand[0] + grand[1]) }
  summary.getCell('B5').value = { formula: `${sheetSum('F')}+${sheetSum('G')}`, result: round(grand[2] + grand[3]) }
  summary.getCell('B6').value = { formula: sheetSum('H'), result: grand[4] }
  summary.getCell('B7').value = { formula: 'SUM(B4:B6)', result: round(grand.reduce((a, b) => a + b, 0)) }
  summary.getCell('B4').numFmt = currency; summary.getCell('B5').numFmt = currency; summary.getCell('B6').numFmt = currency; summary.getCell('B7').numFmt = currency
  summary.addRow(['TOTAL', '', '', ...grand.map((v, i) => ({ formula: sheetSum(String.fromCharCode(68 + i)), result: v })), { formula: sheetSum('I'), result: round(grand.reduce((a, b) => a + b, 0)) }])
  money(summary, ['D','E','F','G','H','I']); money(detail, ['G','K','L','M','N','P','R','T','V','W','X','Y']); money(encash, ['F','L','M'])
  ;['H','I','J','Q','S'].forEach(c => { detail.getColumn(c).numFmt = '0.00%' })
  ;['I','J','K'].forEach(c => { encash.getColumn(c).numFmt = '0.00%' })
  ;['E','F','O','U'].forEach(c => { detail.getColumn(c).numFmt = '0' })
  encash.getColumn('G').numFmt = '0'; encash.getColumn('H').numFmt = '0'
  for (const [sheet, headerRow, endRow, endCol] of [[summary, 10, sumLast, 9], [detail, 5, detailLast, 26], [encash, 5, encTotal - 1, 13]] as const) {
    if (endRow >= headerRow) sheet.autoFilter = { from: { row: headerRow, column: 1 }, to: { row: endRow, column: endCol } }
    sheet.eachRow((row, rowNum) => { if (rowNum > headerRow) row.eachCell(c => { c.alignment = { vertical: 'top', wrapText: false }; if (rowNum % 2 === 0) c.fill = { type: 'pattern', pattern: 'solid', fgColor: { argb: 'FFF0F7F3' } } }) })
    sheet.getColumn('A').numFmt = '@'
  }
  return wb
}
