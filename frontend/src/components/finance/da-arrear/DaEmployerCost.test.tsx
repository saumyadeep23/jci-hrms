import { render, screen, fireEvent } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { DaProjectionSummaryCards } from './DaProjectionSummaryCards'
import { EmployeeArrearScheduleTable } from './EmployeeArrearScheduleTable'
import type { IdaProjectionEmployeeResponse, IdaProjectionSummaryResponse } from '../../../types/api'

const employee: IdaProjectionEmployeeResponse = {
  employeeId: 1, employeeCode: '2800', fullName: 'Test Employee', designation: 'Officer', pensionScheme: 'CPF',
  totalMonthsCount: 1, totalGrossArrears: 100, totalEmployeeCpfArrear: 12, totalEmployerJcpfArrear: 12,
  totalEmployeeNpsArrear: 0, totalEmployerNpsArrear: 0, totalTransportArrear: 20,
  totalLeaveEncashmentArrear: 5, totalNetArrearPayable: 93, totalEmployerCost: 137,
  monthlyBreakups: [{ salMonth: 10, salYear: 2026, monthLabel: 'Oct 2026', totalDays: 31, paidDays: 29,
    actualBasicPay: 3000, oldDaRate: 55.7, newDaRate: 59.1, deltaDa: 100, employeeCpfArrear: 12,
    employerJcpfArrear: 12, employeeNpsArrear: 0, employerNpsArrear: 0, netMonthlyArrear: 88,
    employerCostMonthly: 132, transportArrear: 20 }],
}
const batch = { projectionCode: 'TEST', scaleType: 'IDA', oldDaRate: 55.7, newDaRate: 59.1, status: 'DRAFT',
  totalActiveEmployees: 1, totalMonthlyGrossDelta: 120, totalMonthlyEmployerCostDelta: 132,
  totalArrearGrossOutgo: 100, totalEmployerCostOutgo: 137 } as IdaProjectionSummaryResponse

describe('DA employer financial involvement', () => {
  it('shows transport and total employer cost without employee deductions', () => {
    render(<DaProjectionSummaryCards batch={batch} employees={[employee]} />)
    expect(screen.getByText('Allowance Arrear (DA + TA)')).toBeInTheDocument()
    expect(screen.getByText('₹120.00')).toBeInTheDocument()
    expect(screen.getByText('₹137.00')).toBeInTheDocument()
    expect(screen.queryByText(/Employee CPF|Employee NPS/)).not.toBeInTheDocument()
  })
  it('uses employer amounts in employee and monthly schedules, with integer days', () => {
    render(<EmployeeArrearScheduleTable employees={[employee]} />)
    expect(screen.queryByText('Deductions')).not.toBeInTheDocument()
    expect(screen.queryByText('Net Arrear Payable')).not.toBeInTheDocument()
    expect(screen.getByText('₹137.00')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Monthly detail for 2800' }))
    expect(screen.getByText('29')).toBeInTheDocument()
    expect(screen.getByText('₹132.00')).toBeInTheDocument()
    expect(screen.queryByText('Employee PF')).not.toBeInTheDocument()
  })
  it('shows the nine requested columns and sorts employee codes ascending', () => {
    render(<EmployeeArrearScheduleTable employees={[{ ...employee, employeeId: 2, employeeCode: '2915' }, employee]} />)
    const headers = screen.getAllByRole('columnheader').map((h) => h.textContent)
    expect(headers).toEqual(['Emp. Code', 'Full Name', 'Designation', 'DA Arrear', 'Transport Arrear', 'JCPF', 'Employer NPS', 'EL Encashment', 'Total'])
    const rows = screen.getAllByRole('row')
    expect(rows[1]).toHaveTextContent('2800')
    expect(rows[2]).toHaveTextContent('2915')
  })})

