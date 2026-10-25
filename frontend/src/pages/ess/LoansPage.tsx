import { useSearchParams } from 'react-router-dom'
import { PageHeader } from '../../components/common/ui'
import { CheckEligibilityApplyTab } from './loans/CheckEligibilityApplyTab'
import { MyApplicationsTab } from './loans/MyApplicationsTab'
import { MyLoansTab } from './loans/MyLoansTab'

type LoansTab = 'loans' | 'apply' | 'applications'

const TABS: { key: LoansTab; label: string }[] = [
  { key: 'loans', label: 'My Loans' },
  { key: 'apply', label: 'Check Eligibility & Apply' },
  { key: 'applications', label: 'My Applications' },
]

/**
 * The unified "Loans & Advances" Employee Workspace dashboard action - merges the former standalone
 * "Loans & Advances" page (a generic EMI calculator with no real self-service, see git history) and the
 * "CPF Loans & Advances Simulator" into one page covering both CPF Trust and JCIECCS: My Loans (what you
 * have), Check Eligibility & Apply (what you could get, and applying for it), My Applications (what you've
 * submitted and its status). /ess/cpf/loan-simulator now redirects here with ?tab=apply&scheme=CPF so the
 * old bookmark keeps working.
 */
export function LoansPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const tabParam = searchParams.get('tab')
  const tab: LoansTab = tabParam === 'apply' || tabParam === 'applications' ? tabParam : 'loans'
  const schemeParam = searchParams.get('scheme')
  const initialScheme = schemeParam === 'CPF' || schemeParam === 'JCIECCS' ? schemeParam : null

  function selectTab(next: LoansTab) {
    const params = new URLSearchParams(searchParams)
    params.set('tab', next)
    if (next !== 'apply') params.delete('scheme')
    setSearchParams(params, { replace: true })
  }

  return (
    <div>
      <PageHeader title="Loans & Advances" description="Your CPF Trust and JCIECCS loans - view what you have, check eligibility, and apply." />

      <div className="mb-6 flex flex-wrap gap-2 border-b border-slate-200 pb-3">
        {TABS.map((t) => (
          <button
            key={t.key}
            type="button"
            onClick={() => selectTab(t.key)}
            className={`rounded-full px-4 py-2 text-sm font-medium transition-colors ${
              tab === t.key ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600 hover:bg-slate-200'
            }`}
          >
            {t.label}
          </button>
        ))}
      </div>

      {tab === 'loans' && <MyLoansTab />}
      {tab === 'apply' && <CheckEligibilityApplyTab initialScheme={initialScheme} />}
      {tab === 'applications' && <MyApplicationsTab />}
    </div>
  )
}
