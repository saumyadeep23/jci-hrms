import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { TransportAllowanceTab } from './TransportAllowanceTab'
import { ProcurementAllowanceTab } from './ProcurementAllowanceTab'
import { PtaxSlabsTab } from './PtaxSlabsTab'
import { HraRatesTab } from './HraRatesTab'
import { SalaryStatutoryHeadsTab } from './SalaryStatutoryHeadsTab'
import { StatutoryParametersTab } from './StatutoryParametersTab'
import { DaRateHistoryPage } from '../../../finance/DaRateHistoryPage'

const TABS = [
  { key: 'da-rates', label: 'DA Rate Manager' },
  { key: 'transport-allowances', label: 'Transport Allowance' },
  { key: 'procurement-allowances', label: 'Procurement Allowance' },
  { key: 'ptax-slabs', label: 'Professional Tax Slabs' },
  { key: 'hra-rates', label: 'HRA Rates' },
  { key: 'heads', label: 'Salary & Statutory Heads' },
  { key: 'statutory-parameters', label: 'Statutory Parameters' },
] as const

type TabKey = (typeof TABS)[number]['key']

function isTabKey(value: string | null): value is TabKey {
  return TABS.some((t) => t.key === value)
}

/** JCI Payroll Engine master configuration console, including the DA Rate Manager. Initial tab can be deep-linked via ?tab=. */
export function PayrollMastersPage({ embedded = false }: { embedded?: boolean }) {
  const [searchParams, setSearchParams] = useSearchParams()
  const requestedTab = searchParams.get(embedded ? 'masterTab' : 'tab')
  const [tab, setTab] = useState<TabKey>(isTabKey(requestedTab) ? requestedTab : 'transport-allowances')

  function selectTab(next: TabKey) {
    setTab(next)
    if (embedded) {
      setSearchParams(current => {
        const nextParams = new URLSearchParams(current)
        nextParams.set('masterTab', next)
        return nextParams
      }, { replace: true })
      return
    }
    setSearchParams({ tab: next }, { replace: true })
  }

  return (
    <div>
      <div className="mb-6 flex flex-wrap gap-2 border-b border-slate-200 pb-3">
        {TABS.map((t) => (
          <button
            key={t.key}
            type="button"
            onClick={() => selectTab(t.key)}
            className={`rounded-md px-3 py-1.5 text-sm font-medium ${
              tab === t.key ? 'bg-brand-forest text-white' : 'text-slate-600 hover:bg-slate-100'
            }`}
          >
            {t.label}
          </button>
        ))}
      </div>

      {tab === 'transport-allowances' && <TransportAllowanceTab />}
      {tab === 'da-rates' && <DaRateHistoryPage />}
      {tab === 'procurement-allowances' && <ProcurementAllowanceTab />}
      {tab === 'ptax-slabs' && <PtaxSlabsTab />}
      {tab === 'hra-rates' && <HraRatesTab />}
      {tab === 'heads' && <SalaryStatutoryHeadsTab />}
      {tab === 'statutory-parameters' && <StatutoryParametersTab />}
    </div>
  )
}
