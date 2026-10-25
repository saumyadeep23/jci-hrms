import { PageHeader } from '../../components/common/ui'
import { TaxRegimeDeclarationPanel } from './TaxRegimeDeclarationPanel'

/** Standalone, bookmarkable route for the same declaration panel the TDS Workspace's "My Tax Declaration" tab renders - see TaxRegimeDeclarationPanel for the actual behaviour. */
export function TaxRegimeDeclarationPage() {
  return (
    <div>
      <PageHeader title="Tax Regime Declaration" description="Choose the Old or New income-tax regime for the current financial year." />
      <TaxRegimeDeclarationPanel />
    </div>
  )
}
