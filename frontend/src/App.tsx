import { Navigate, Route, Routes } from 'react-router-dom'
import { AppShell } from './components/layout/AppShell'
import { ProtectedRoute } from './components/common/ProtectedRoute'
import type { Role } from './types/auth'
import { lazy, Suspense } from 'react'

import { LoginPage } from './pages/auth/LoginPage'
import { ForgotPasswordPage } from './pages/auth/ForgotPasswordPage'
import { PasswordCredentialPage } from './pages/auth/PasswordCredentialPage'
import { ActivationPage } from './pages/auth/ActivationPage'
import { DashboardPage } from './pages/DashboardPage'
import { AttendancePunchPage } from './pages/attendance/AttendancePunchPage'

const EmployeeOnboardingPage = lazy(() => import('./pages/admin/EmployeeOnboardingPage').then(m => ({ default: m.EmployeeOnboardingPage })))
const LeaveSanctionAuthorityPage = lazy(() => import('./pages/admin/LeaveSanctionAuthorityPage').then(m => ({ default: m.LeaveSanctionAuthorityPage })))
const SalarySlipsPage = lazy(() => import('./pages/ess/SalarySlipsPage').then(m => ({ default: m.SalarySlipsPage })))
const PfStatementPage = lazy(() => import('./pages/ess/PfStatementPage').then(m => ({ default: m.PfStatementPage })))
const Form16Page = lazy(() => import('./pages/ess/Form16Page').then(m => ({ default: m.Form16Page })))
const ProfilePage = lazy(() => import('./pages/ess/ProfilePage').then(m => ({ default: m.ProfilePage })))
const ProfileDevicesPage = lazy(() => import('./pages/ess/ProfileDevicesPage').then(m => ({ default: m.ProfileDevicesPage })))
const ProfileBiometricRegistrationPage = lazy(() => import('./pages/ess/ProfileBiometricRegistrationPage').then(m => ({ default: m.ProfileBiometricRegistrationPage })))
const PersonalParticularsPage = lazy(() => import('./pages/ess/PersonalParticularsPage').then(m => ({ default: m.PersonalParticularsPage })))
const PersonalParticularsChangeRequestAdminPage = lazy(() => import('./pages/admin/PersonalParticularsChangeRequestAdminPage').then(m => ({ default: m.PersonalParticularsChangeRequestAdminPage })))
const BankAccountChangeRequestAdminPage = lazy(() => import('./pages/admin/BankAccountChangeRequestAdminPage').then(m => ({ default: m.BankAccountChangeRequestAdminPage })))
const QualificationChangeRequestsPage = lazy(() => import('./pages/ess/QualificationChangeRequestsPage').then(m => ({ default: m.QualificationChangeRequestsPage })))
const FamilyNomineeChangeRequestsPage = lazy(() => import('./pages/ess/FamilyNomineeChangeRequestsPage').then(m => ({ default: m.FamilyNomineeChangeRequestsPage })))
const FamilyNomineeChangeRequestAdminPage = lazy(() => import('./pages/admin/PersonnelChangeRequestPages').then(m => ({ default: m.FamilyNomineeChangeRequestAdminPage })))
const QualificationChangeRequestAdminPage = lazy(() => import('./pages/admin/PersonnelChangeRequestPages').then(m => ({ default: m.QualificationChangeRequestAdminPage })))
const ServiceBookPage = lazy(() => import('./pages/ess/ServiceBookPage').then(m => ({ default: m.ServiceBookPage })))
const EsbHrWorkspacePage = lazy(() => import('./pages/pims/EsbHrWorkspacePage').then(m => ({ default: m.EsbHrWorkspacePage })))
const MyTransfersPage = lazy(() => import('./pages/ess/MyTransfersPage').then(m => ({ default: m.MyTransfersPage })))
const TourRequestsPage = lazy(() => import('./pages/ess/TourRequestsPage').then(m => ({ default: m.TourRequestsPage })))
const IprEmployeePage = lazy(() => import('./pages/ipr/IprEmployeePage').then(m => ({ default: m.IprEmployeePage })))
const IprCollectionPage = lazy(() => import('./pages/ipr/IprCollectionPage').then(m => ({ default: m.IprCollectionPage })))
const IprAnalyticsPage = lazy(() => import('./pages/ipr/IprAnalyticsPage').then(m => ({ default: m.IprAnalyticsPage })))
const LeavePage = lazy(() => import('./pages/ess/LeavePage').then(m => ({ default: m.LeavePage })))
const LoansPage = lazy(() => import('./pages/ess/LoansPage').then(m => ({ default: m.LoansPage })))
const AparSelfAppraisalPage = lazy(() => import('./pages/ess/AparSelfAppraisalPage').then(m => ({ default: m.AparSelfAppraisalPage })))
const EmployeeDirectoryPage = lazy(() => import('./pages/hr/EmployeeDirectoryPage').then(m => ({ default: m.EmployeeDirectoryPage })))
const LeaveSanctionQueuePage = lazy(() => import('./pages/hr/LeaveSanctionQueuePage').then(m => ({ default: m.LeaveSanctionQueuePage })))
const AttendancePeriodPage = lazy(() => import('./pages/hr/AttendancePeriodPage').then(m => ({ default: m.AttendancePeriodPage })))
const BasLogImportPage = lazy(() => import('./pages/hr/BasLogImportPage').then(m => ({ default: m.BasLogImportPage })))
const OfficeAttendanceConcessionPage = lazy(() => import('./pages/hr/OfficeAttendanceConcessionPage').then(m => ({ default: m.OfficeAttendanceConcessionPage })))
const LeaveFinancialProcessingPage = lazy(() => import('./pages/hr/LeaveFinancialProcessingPage').then(m => ({ default: m.LeaveFinancialProcessingPage })))
const LeaveAdministrationPage = lazy(() => import('./pages/hr/LeaveAdministrationPage').then(m => ({ default: m.LeaveAdministrationPage })))
const LateCondonationAuthorityPage = lazy(() => import('./pages/hr/LateCondonationAuthorityPage').then(m => ({ default: m.LateCondonationAuthorityPage })))
const RegularizationApprovalQueuePage = lazy(() => import('./pages/hr/RegularizationApprovalQueuePage').then(m => ({ default: m.RegularizationApprovalQueuePage })))
const LeaveEncashmentPage = lazy(() => import('./pages/ess/LeaveEncashmentPage').then(m => ({ default: m.LeaveEncashmentPage })))
const CeaWorkspacePage = lazy(() => import('./pages/claims-bill-workspace/cea-workspace/CeaWorkspacePage').then(m => ({ default: m.CeaWorkspacePage })))
const LeaveBaselineTakeOnPage = lazy(() => import('./pages/admin/LeaveBaselineTakeOnPage').then(m => ({ default: m.LeaveBaselineTakeOnPage })))
const LeavePolicyGovernancePage = lazy(() => import('./pages/admin/LeavePolicyGovernancePage').then(m => ({ default: m.LeavePolicyGovernancePage })))
const PersonalFileConfigurationPage = lazy(() => import('./pages/admin/PersonalFileConfigurationPage').then(m => ({ default: m.PersonalFileConfigurationPage })))
const AparCycleManagementPage = lazy(() => import('./pages/hr/AparCycleManagementPage').then(m => ({ default: m.AparCycleManagementPage })))
const LegacyMigrationPage = lazy(() => import('./pages/hr/LegacyMigrationPage').then(m => ({ default: m.LegacyMigrationPage })))
const DisciplinaryTrackerPage = lazy(() => import('./pages/hr/DisciplinaryTrackerPage').then(m => ({ default: m.DisciplinaryTrackerPage })))
const DaRateHistoryPage = lazy(() => import('./pages/finance/DaRateHistoryPage').then(m => ({ default: m.DaRateHistoryPage })))
const PayrollRunsPage = lazy(() => import('./pages/finance/PayrollRunsPage').then(m => ({ default: m.PayrollRunsPage })))
const AuditLogViewerPage = lazy(() => import('./pages/admin/AuditLogViewerPage').then(m => ({ default: m.AuditLogViewerPage })))
const StateMasterPage = lazy(() => import('./pages/admin/StateMasterPage').then(m => ({ default: m.StateMasterPage })))
const DistrictMasterPage = lazy(() => import('./pages/admin/DistrictMasterPage').then(m => ({ default: m.DistrictMasterPage })))
const RoMasterPage = lazy(() => import('./pages/admin/RoMasterPage').then(m => ({ default: m.RoMasterPage })))
const DpcMasterPage = lazy(() => import('./pages/admin/DpcMasterPage').then(m => ({ default: m.DpcMasterPage })))
const MasterDataConsolePage = lazy(() => import('./pages/admin/MasterDataConsolePage').then(m => ({ default: m.MasterDataConsolePage })))
const PostMasterAdminPage = lazy(() => import('./pages/admin/PostMasterAdminPage').then(m => ({ default: m.PostMasterAdminPage })))
const OnboardingDraftsPage = lazy(() => import('./pages/hr/OnboardingDraftsPage').then(m => ({ default: m.OnboardingDraftsPage })))
const OnboardingWizardPage = lazy(() => import('./pages/hr/onboarding/OnboardingWizardPage').then(m => ({ default: m.OnboardingWizardPage })))
const PimsCommandCentrePage = lazy(() => import('./pages/pims/PimsCommandCentrePage').then(m => ({ default: m.PimsCommandCentrePage })))
const PimsReportsHubPage = lazy(() => import('./pages/reports/PimsReportsHubPage').then(m => ({ default: m.PimsReportsHubPage })))
const AlmsReportsCenterPage = lazy(() => import('./pages/admin/reports/AlmsReportsCenterPage').then(m => ({ default: m.AlmsReportsCenterPage })))
const LeaveApplicationLogPage = lazy(() => import('./pages/admin/reports/LeaveApplicationLogPage').then(m => ({ default: m.LeaveApplicationLogPage })))
const LeaveTypeMasterPage = lazy(() => import('./pages/admin/master/LeaveTypeMasterPage').then(m => ({ default: m.LeaveTypeMasterPage })))
const DeviceMasterPage = lazy(() => import('./pages/admin/attendance/DeviceMasterPage').then(m => ({ default: m.DeviceMasterPage })))
const DutyRosterPage = lazy(() => import('./pages/admin/attendance/DutyRosterPage').then(m => ({ default: m.DutyRosterPage })))
const HolidayMasterPage = lazy(() => import('./pages/admin/master/HolidayMasterPage').then(m => ({ default: m.HolidayMasterPage })))
const FunctionalRolesMasterPage = lazy(() => import('./pages/admin/master/FunctionalRolesMasterPage').then(m => ({ default: m.FunctionalRolesMasterPage })))
const MovementManagementPage = lazy(() => import('./pages/admin/pims/MovementManagementPage').then(m => ({ default: m.MovementManagementPage })))
const PimsDataVerificationPage = lazy(() => import('./pages/admin/pims/PimsDataVerificationPage').then(m => ({ default: m.PimsDataVerificationPage })))
const PostManagementDashboardPage = lazy(() => import('./pages/pims/post-management/PostManagementDashboardPage').then(m => ({ default: m.PostManagementDashboardPage })))
const PostRegisterPage = lazy(() => import('./pages/pims/post-management/PostRegisterPage').then(m => ({ default: m.PostRegisterPage })))
const PostRequestsPage = lazy(() => import('./pages/pims/post-management/PostRequestsPage').then(m => ({ default: m.PostRequestsPage })))
const ReconciliationHoldsPage = lazy(() => import('./pages/pims/post-management/ReconciliationHoldsPage').then(m => ({ default: m.ReconciliationHoldsPage })))
const PostApprovalsPage = lazy(() => import('./pages/pims/post-management/PostApprovalsPage').then(m => ({ default: m.PostApprovalsPage })))
const IncumbencyHistoryPage = lazy(() => import('./pages/pims/post-management/IncumbencyHistoryPage').then(m => ({ default: m.IncumbencyHistoryPage })))
const PostAuditTrailPage = lazy(() => import('./pages/pims/post-management/PostAuditTrailPage').then(m => ({ default: m.PostAuditTrailPage })))
const PostReportsPage = lazy(() => import('./pages/pims/post-management/PostReportsPage').then(m => ({ default: m.PostReportsPage })))
const RosterMappingPage = lazy(() => import('./pages/pims/post-management/RosterMappingPage').then(m => ({ default: m.RosterMappingPage })))
const RosterRegisterPage = lazy(() => import('./pages/pims/post-management/RosterRegisterPage').then(m => ({ default: m.RosterRegisterPage })))
const EstablishmentSummaryPage = lazy(() => import('./pages/pims/post-management/EstablishmentSummaryPage').then(m => ({ default: m.EstablishmentSummaryPage })))
const MovementRequestPage = lazy(() => import('./pages/pims/post-management/MovementRequestPage').then(m => ({ default: m.MovementRequestPage })))
const SeparationPage = lazy(() => import('./pages/pims/post-management/SeparationPage').then(m => ({ default: m.SeparationPage })))
const PostAuthorityManagementPage = lazy(() => import('./pages/pims/post-management/PostAuthorityManagementPage').then(m => ({ default: m.PostAuthorityManagementPage })))
const HierarchyHealthPage = lazy(() => import('./pages/pims/post-management/HierarchyHealthPage').then(m => ({ default: m.HierarchyHealthPage })))
const SanctionedStrengthPage = lazy(() => import('./pages/pims/post-management/SanctionedStrengthPage').then(m => ({ default: m.SanctionedStrengthPage })))
const LegacyPostReconciliationPage = lazy(() => import('./pages/pims/post-management/LegacyPostReconciliationPage').then(m => ({ default: m.LegacyPostReconciliationPage })))
const RpRulesPage = lazy(() => import('./pages/pims/post-management/RpRulesPage').then(m => ({ default: m.RpRulesPage })))
const RpEligibilityPage = lazy(() => import('./pages/pims/post-management/RpEligibilityPage').then(m => ({ default: m.RpEligibilityPage })))
const RpCaseManagementPage = lazy(() => import('./pages/pims/post-management/RpCaseManagementPage').then(m => ({ default: m.RpCaseManagementPage })))
const SeniorityRegisterPage = lazy(() => import('./pages/pims/post-management/SeniorityRegisterPage').then(m => ({ default: m.SeniorityRegisterPage })))
const PromotionOrdersPage = lazy(() => import('./pages/pims/post-management/PromotionOrdersPage').then(m => ({ default: m.PromotionOrdersPage })))
const RecruitmentPage = lazy(() => import('./pages/pims/post-management/RecruitmentPage').then(m => ({ default: m.RecruitmentPage })))
const PimsDataGovernancePage = lazy(() => import('./pages/ess/PimsDataGovernancePage').then(m => ({ default: m.PimsDataGovernancePage })))
const PersonalFilePage = lazy(() => import('./pages/ess/PersonalFilePage').then(m => ({ default: m.PersonalFilePage })))
const PayrollMastersPage = lazy(() => import('./pages/admin/master/payroll/PayrollMastersPage').then(m => ({ default: m.PayrollMastersPage })))
const NpsDeclarationDeskPage = lazy(() => import('./pages/hr/NpsDeclarationDeskPage').then(m => ({ default: m.NpsDeclarationDeskPage })))
const NpsComplianceDashboardPage = lazy(() => import('./pages/admin/payroll/NpsComplianceDashboardPage').then(m => ({ default: m.NpsComplianceDashboardPage })))
const IncomingTransfersPage = lazy(() => import('./pages/payroll/trust/IncomingTransfersPage').then(m => ({ default: m.IncomingTransfersPage })))
const CpfPassbookView = lazy(() => import('./pages/payroll/trust/CpfPassbookView').then(m => ({ default: m.CpfPassbookView })))
const CpfInterestRateEntryPage = lazy(() => import('./pages/payroll/trust/CpfInterestRateEntryPage').then(m => ({ default: m.CpfInterestRateEntryPage })))
const CpfInterestManagementPage = lazy(() => import('./pages/payroll/trust/CpfInterestManagementPage').then(m => ({ default: m.CpfInterestManagementPage })))
const CpfWithdrawalRulesPage = lazy(() => import('./pages/payroll/trust/CpfWithdrawalRulesPage').then(m => ({ default: m.CpfWithdrawalRulesPage })))
const CpfMembersListPage = lazy(() => import('./pages/payroll/trust/CpfMembersListPage').then(m => ({ default: m.CpfMembersListPage })))
const CpfLoansPage = lazy(() => import('./pages/payroll/trust/loans/CpfLoansPage').then(m => ({ default: m.CpfLoansPage })))
const CpfReportsRegistersPage = lazy(() => import('./pages/payroll/trust/loans/CpfReportsRegistersPage').then(m => ({ default: m.CpfReportsRegistersPage })))
const CpfDisputeAdminPage = lazy(() => import('./pages/admin/cpf/CpfDisputeAdminPage').then(m => ({ default: m.CpfDisputeAdminPage })))
const LtcRegisterPage = lazy(() => import('./pages/pims/ltc/LtcRegisterPage').then(m => ({ default: m.LtcRegisterPage })))
const LtcPortalPage = lazy(() => import('./pages/pims/ltc/LtcPortalPage').then(m => ({ default: m.LtcPortalPage })))
const LtcWorkbenchPage = lazy(() => import('./pages/pims/ltc/LtcWorkbenchPage').then(m => ({ default: m.LtcWorkbenchPage })))
const LtcEntitlementManagePage = lazy(() => import('./pages/pims/ltc/LtcEntitlementManagePage').then(m => ({ default: m.LtcEntitlementManagePage })))
const LtcReportsDashboardPage = lazy(() => import('./pages/pims/ltc/LtcReportsDashboardPage').then(m => ({ default: m.LtcReportsDashboardPage })))
const LtcAuditPage = lazy(() => import('./pages/pims/ltc/LtcAuditPage').then(m => ({ default: m.LtcAuditPage })))
const LtcGovtNotificationPage = lazy(() => import('./pages/pims/ltc/LtcGovtNotificationPage').then(m => ({ default: m.LtcGovtNotificationPage })))
const BasicPayRegisterPage = lazy(() => import('./pages/pims/basic-pay/BasicPayRegisterPage').then(m => ({ default: m.BasicPayRegisterPage })))
const BasicPayIncrementBatchPage = lazy(() => import('./pages/pims/basic-pay/BasicPayIncrementBatchPage').then(m => ({ default: m.BasicPayIncrementBatchPage })))
const BasicPayBatchHistoryPage = lazy(() => import('./pages/pims/basic-pay/BasicPayBatchHistoryPage').then(m => ({ default: m.BasicPayBatchHistoryPage })))
const JciEccsDashboardPage = lazy(() => import('./pages/coop/jcieccs/JciEccsDashboardPage').then(m => ({ default: m.JciEccsDashboardPage })))
const MemberDirectoryPage = lazy(() => import('./pages/coop/jcieccs/MemberDirectoryPage').then(m => ({ default: m.MemberDirectoryPage })))
const ThriftLedgerPage = lazy(() => import('./pages/coop/jcieccs/ThriftLedgerPage').then(m => ({ default: m.ThriftLedgerPage })))
const MemberStagingPage = lazy(() => import('./pages/coop/jcieccs/MemberStagingPage').then(m => ({ default: m.MemberStagingPage })))
const ActiveLoansPage = lazy(() => import('./pages/coop/jcieccs/ActiveLoansPage').then(m => ({ default: m.ActiveLoansPage })))
const ApplyLoanPage = lazy(() => import('./pages/coop/jcieccs/ApplyLoanPage').then(m => ({ default: m.ApplyLoanPage })))
const RestructureTopUpPage = lazy(() => import('./pages/coop/jcieccs/RestructureTopUpPage').then(m => ({ default: m.RestructureTopUpPage })))
const LoanRequestsAdminPage = lazy(() => import('./pages/coop/jcieccs/LoanRequestsAdminPage').then(m => ({ default: m.LoanRequestsAdminPage })))
const CashRepaymentPage = lazy(() => import('./pages/coop/jcieccs/CashRepaymentPage').then(m => ({ default: m.CashRepaymentPage })))
const PayrollDemandsPage = lazy(() => import('./pages/coop/jcieccs/PayrollDemandsPage').then(m => ({ default: m.PayrollDemandsPage })))
const DeductionReconciliationPage = lazy(() => import('./pages/coop/jcieccs/DeductionReconciliationPage').then(m => ({ default: m.DeductionReconciliationPage })))
const AuditTrailPage = lazy(() => import('./pages/coop/jcieccs/AuditTrailPage').then(m => ({ default: m.AuditTrailPage })))
const IntegrityCheckPage = lazy(() => import('./pages/coop/jcieccs/IntegrityCheckPage').then(m => ({ default: m.IntegrityCheckPage })))
const SeparationClearancePage = lazy(() => import('./pages/coop/jcieccs/SeparationClearancePage').then(m => ({ default: m.SeparationClearancePage })))
const LoanMasterAdminPage = lazy(() => import('./pages/coop/jcieccs/LoanMasterAdminPage').then(m => ({ default: m.LoanMasterAdminPage })))
const ClaimsBillWorkspacePage = lazy(() => import('./pages/claims-bill-workspace/ClaimsBillWorkspacePage').then(m => ({ default: m.ClaimsBillWorkspacePage })))
const TadaWorkspacePage = lazy(() => import('./pages/claims-bill-workspace/TadaWorkspacePage').then(m => ({ default: m.TadaWorkspacePage })))
const PayrollReadinessPage = lazy(() => import('./pages/claims-bill-workspace/PayrollReadinessPage').then(m => ({ default: m.PayrollReadinessPage })))
const PaymentReadyInboxPage = lazy(() => import('./pages/claims-bill-workspace/PaymentReadyInboxPage').then(m => ({ default: m.PaymentReadyInboxPage })))
const ArrearBillLedgerPage = lazy(() => import('./pages/claims-bill-workspace/ArrearBillLedgerPage').then(m => ({ default: m.ArrearBillLedgerPage })))
const ClaimsBillPayrollBatchPage = lazy(() => import('./pages/claims-bill-workspace/ClaimsBillPayrollBatchPage').then(m => ({ default: m.ClaimsBillPayrollBatchPage })))
const PayrollWorkspacePage = lazy(() => import('./pages/claims-bill-workspace/payroll-workspace/PayrollWorkspacePage').then(m => ({ default: m.PayrollWorkspacePage })))
const NpsDeclarationPage = lazy(() => import('./pages/ess/NpsDeclarationPage').then(m => ({ default: m.NpsDeclarationPage })))
const TaxRegimeDeclarationPage = lazy(() => import('./pages/ess/TaxRegimeDeclarationPage').then(m => ({ default: m.TaxRegimeDeclarationPage })))
const TdsWorkspacePage = lazy(() => import('./pages/tds-workspace/TdsWorkspacePage').then(m => ({ default: m.TdsWorkspacePage })))
const RemittanceWorkspacePage = lazy(() => import('./pages/remittance-workspace/RemittanceWorkspacePage').then(m => ({ default: m.RemittanceWorkspacePage })))
const TadaEntitlementPage = lazy(() => import('./pages/ess/TadaEntitlementPage').then(m => ({ default: m.TadaEntitlementPage })))
const TravelClaimCalculationPage = lazy(() => import('./pages/ess/TravelClaimCalculationPage').then(m => ({ default: m.TravelClaimCalculationPage })))
const TravelClaimPortalPage = lazy(() => import('./pages/ess/TravelClaimPortalPage').then(m => ({ default: m.TravelClaimPortalPage })))
const TravelClaimPhysicalBillReceiptWorkspacePage = lazy(() => import('./pages/hr/TravelClaimPhysicalBillReceiptWorkspacePage').then(m => ({ default: m.TravelClaimPhysicalBillReceiptWorkspacePage })))
const TravelClaimFinanceWorkspacePage = lazy(() => import('./pages/finance/TravelClaimFinanceWorkspacePage').then(m => ({ default: m.TravelClaimFinanceWorkspacePage })))
const TadaPolicyGovernancePage = lazy(() => import('./pages/admin/TadaPolicyGovernancePage').then(m => ({ default: m.TadaPolicyGovernancePage })))
const MedicalWorkspacePage = lazy(() => import('./pages/medical/MedicalWorkspacePage').then(m => ({ default: m.MedicalWorkspacePage })))

/** Shown while a lazily-loaded route chunk is still downloading - kept intentionally minimal so it never flashes jarringly on a fast connection. */
function RouteLoadingFallback() {
  return (
    <div className="flex h-full min-h-[50vh] w-full items-center justify-center">
      <div className="h-8 w-8 animate-spin rounded-full border-2 border-slate-300 border-t-emerald-700" aria-label="Loading" role="status" />
    </div>
  )
}


const HR_ROLES: Role[] = ['HR_ADMIN', 'HR_ADMIN_PERS', 'HR_ADMIN_EST', 'SUPER_ADMIN']
// Regularization decisions are restricted by the API to the request's designated approver.
// A HoD therefore needs no HR-admin role just to open the queue.
const REGULARIZATION_APPROVAL_QUEUE_ROLES: Role[] = ['USER', 'EMPLOYEE', ...HR_ROLES]
const HR_DIRECTORY_ROLES: Role[] = ['HR_ADMIN', 'HR_ADMIN_PERS', 'HR_MAKER_PERS', 'HR_ADMIN_BILL', 'HR_MAKER_BILL', 'HR_ADMIN_EST', 'HR_MAKER_EST', 'SUPER_ADMIN']
const HR_MASTER_DATA_ROLES: Role[] = ['HR_ADMIN', 'HR_ADMIN_PERS']
const LEAVE_BASELINE_ROLES: Role[] = ['HR_ADMIN', 'HR_ADMIN_PERS', 'HR_MAKER_PERS']
const FINANCE_ROLES: Role[] = ['FINANCE_ADMIN', 'SUPER_ADMIN']
// Payroll Batch disbursement is also available to the designated HR Bill administrator and
// Finance Disbursement administrator; this list is intentionally narrower than FINANCE_ROLES.
const PAYROLL_BATCH_ROLES: Role[] = ['FINANCE_ADMIN', 'FIN_ADMIN_DISB', 'HR_ADMIN_BILL', 'SUPER_ADMIN']
const SUPER_ADMIN_ROLES: Role[] = ['SUPER_ADMIN']
const ALMS_REPORT_ROLES: Role[] = ['HR_ADMIN', 'HR_ADMIN_PERS', 'HR_ADMIN_EST', 'FINANCE_ADMIN', 'SUPER_ADMIN']
/** Matches CpfTrustController/CpfLoanController's own @PreAuthorize exactly. */
const CPF_TRUST_ROLES: Role[] = ['FIN_ADMIN_CPF', 'FIN_MAKER_CPF', 'FIN_ADMIN']
/** Matches PayrollMasterController's own @PreAuthorize (HR_ADMIN_BILL added via its PAYROLL_MASTER_APPROVE permission grant - see V97/V203). */
const PAYROLL_MASTER_ROLES: Role[] = ['HR_ADMIN', 'HR_ADMIN_BILL', 'BILL_SUPERVISOR', 'FINANCE_ADMIN']
/** Employee Claims & Bill Workspace - matches the CLAIMS_BILL_VIEW/PREPARE/REVIEW/FINALIZE permissions granted to HR_ADMIN and HR_ADMIN_BILL only (V203). Deliberately excludes FINANCE_ADMIN - financial approval/disbursement stays on Finance's own screens. */
const CLAIMS_BILL_WORKSPACE_PERMISSIONS = ['CLAIMS_BILL_VIEW', 'CLAIMS_BILL_PREPARE', 'ARREAR_BILL_PREPARE']
/** CEA (Children Education Allowance) 7-tab workspace (V265) - replaces the former hardcoded roles=['HR_ADMIN', 'FINANCE_ADMIN'] gate (FINANCE_ADMIN was never a seeded role). Tabs self-gate further by the more specific CEA_* permission each needs. */
const CEA_WORKSPACE_PERMISSIONS = ['CEA_CLAIM_VIEW', 'CEA_HR_VIEW', 'CEA_FINANCE_VIEW', 'CEA_REGISTER_VIEW']
/** TA4 HR Bill Receipt and Verification workspace - matches TRAVEL_CLAIM_PHYSICAL_RECEIPT_VIEW, granted to HR_MAKER_BILL/HR_ADMIN_BILL/HR_ADMIN (V217). Write actions are gated per-button inside the page by the finer-grained RECORD/REVOKE/CONFIRM/FORWARD permissions. */
const TRAVEL_CLAIM_PHYSICAL_RECEIPT_PERMISSIONS = ['TRAVEL_CLAIM_PHYSICAL_RECEIPT_VIEW']
/** TA5 Finance Bill Examination, Approval, and Payment Recording workspace - matches TRAVEL_CLAIM_FINANCE_VIEW, granted to FIN_MAKER_DISB/FIN_ADMIN_DISB/FIN_ADMIN (read-write) and HR_ADMIN_BILL/HR_ADMIN (read-only, for the re-forward action) (V219). Write actions are gated per-button inside the page by the finer-grained EXAMINE/RETURN_TO_HR/APPROVE/FORWARD_TO_FINANCE and DISBURSEMENT_* permissions. */
const TRAVEL_CLAIM_FINANCE_PERMISSIONS = ['TRAVEL_CLAIM_FINANCE_VIEW']
/** Matches JciEccsLoanController/JciEccsMemberController/JciEccsPayrollBatchController's own @PreAuthorize exactly. */
const JCIECCS_ROLES: Role[] = ['COOP_ADMIN', 'FINANCE_ADMIN', 'SUPER_ADMIN', 'JCIECCS_ADMIN', 'JCIECCS_MAKER']
/** Matches JciEccsMigrationController's own @PreAuthorize exactly (narrower - no FINANCE_ADMIN). */
const JCIECCS_MIGRATION_ROLES: Role[] = ['COOP_ADMIN', 'SUPER_ADMIN', 'JCIECCS_ADMIN']
/** No backend controller exists yet for separation/no-dues clearance (see SeparationClearancePage) - widened to include HR_ADMIN since this is as much an HR process as a co-op one. */
const JCIECCS_SETTLEMENT_ROLES: Role[] = ['HR_ADMIN', 'COOP_ADMIN', 'FINANCE_ADMIN', 'SUPER_ADMIN']

function Protected({ children, roles, permissions, anyOf }: { children: React.ReactNode; roles?: Role[]; permissions?: string[]; anyOf?: boolean }) {
  return (
    <ProtectedRoute roles={roles} permissions={permissions} anyOf={anyOf}>
      <AppShell>{children}</AppShell>
    </ProtectedRoute>
  )
}

function App() {
  return (
    <Suspense fallback={<RouteLoadingFallback />}>
      <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route path="/forgot-password" element={<ForgotPasswordPage />} />
      <Route path="/setup-password" element={<PasswordCredentialPage mode="setup" />} />
      <Route path="/reset-password" element={<PasswordCredentialPage mode="reset" />} />
      <Route path="/activate" element={<ActivationPage />} />

      <Route path="/" element={<Protected><DashboardPage /></Protected>} />
      <Route path="/admin/users" element={<Protected permissions={['USER_VIEW']}><EmployeeOnboardingPage /></Protected>} />
      <Route path="/admin/onboarding" element={<Protected permissions={['USER_VIEW']}><EmployeeOnboardingPage /></Protected>} />
      <Route path="/attendance" element={<Protected><AttendancePunchPage /></Protected>} />

      <Route path="/payslips" element={<Navigate to="/ess/salary-slips" replace />} />
      <Route path="/ess/salary-slips" element={<Protected><SalarySlipsPage /></Protected>} />
      <Route path="/pf-statement" element={<Protected><PfStatementPage /></Protected>} />
      {/* Merged Loans & Advances dashboard: the former standalone simulator now lives in /loans' own
          Check Eligibility & Apply tab with CPF preselected - this keeps the old bookmark working. */}
      <Route path="/ess/cpf/loan-simulator" element={<Navigate to="/loans?tab=apply&scheme=CPF" replace />} />
      <Route path="/form16" element={<Protected><Form16Page /></Protected>} />
      <Route path="/profile" element={<Protected><ProfilePage /></Protected>} />
      <Route path="/profile/devices" element={<Protected><ProfileDevicesPage /></Protected>} />
      <Route path="/profile/biometric-registration" element={<Protected><ProfileBiometricRegistrationPage /></Protected>} />
      <Route path="/ess/personal-particulars" element={<Protected><PersonalParticularsPage /></Protected>} />
      <Route path="/admin/personal-particulars/change-requests" element={<Protected roles={HR_ROLES}><PersonalParticularsChangeRequestAdminPage /></Protected>} />
      <Route path="/admin/bank-account/change-requests" element={<Protected permissions={['PERSONNEL_CHANGE_VIEW']}><BankAccountChangeRequestAdminPage /></Protected>} />
      <Route path="/ess/qualifications" element={<Protected><QualificationChangeRequestsPage /></Protected>} />
      <Route path="/ess/family-nominees" element={<Protected><FamilyNomineeChangeRequestsPage /></Protected>} />
      <Route path="/admin/qualifications/change-requests" element={<Protected permissions={['PERSONNEL_CHANGE_VIEW']}><QualificationChangeRequestAdminPage /></Protected>} />
      <Route path="/admin/family-nominees/change-requests" element={<Protected permissions={['PERSONNEL_CHANGE_VIEW']}><FamilyNomineeChangeRequestAdminPage /></Protected>} />
      <Route path="/service-book" element={<Protected><ServiceBookPage /></Protected>} />
      <Route path="/pims/esb-workspace" element={<Protected roles={HR_ROLES}><EsbHrWorkspacePage /></Protected>} />
      <Route path="/my-transfers" element={<Protected><MyTransfersPage /></Protected>} />
      <Route path="/tours" element={<Protected><TourRequestsPage key="my-tours" /></Protected>} />
      <Route path="/self-service/ipr" element={<Protected><IprEmployeePage /></Protected>} />
      <Route path="/hr/ipr" element={<Protected permissions={['IPR_COLLECTION_MANAGE']}><IprCollectionPage /></Protected>} />
      <Route path="/vigilance/ipr" element={<Protected permissions={['IPR_ANALYTICS_VIEW']}><IprAnalyticsPage /></Protected>} />
      <Route path="/tour-approvals" element={<Protected><TourRequestsPage key="tour-approvals" approval /></Protected>} />
      <Route path="/leaves" element={<Protected><LeavePage /></Protected>} />
      <Route path="/self-service/leave/encashment" element={<Protected><LeaveEncashmentPage /></Protected>} />
      <Route path="/self-service/cea-claims" element={<Protected><CeaWorkspacePage /></Protected>} />
      <Route path="/loans" element={<Protected><LoansPage /></Protected>} />
      <Route path="/apar" element={<Protected><AparSelfAppraisalPage /></Protected>} />

      <Route path="/pims" element={<Protected roles={HR_DIRECTORY_ROLES}><PimsCommandCentrePage /></Protected>} />
      <Route path="/reports/pims" element={<Protected roles={['HR_ADMIN', 'HR_ADMIN_PERS', 'SUPER_ADMIN']}><PimsReportsHubPage /></Protected>} />
      <Route path="/employees" element={<Protected roles={HR_DIRECTORY_ROLES}><EmployeeDirectoryPage /></Protected>} />
      <Route path="/onboarding/drafts" element={<Protected roles={HR_ROLES}><OnboardingDraftsPage /></Protected>} />
      <Route path="/onboarding/new" element={<Protected roles={HR_ROLES}><OnboardingWizardPage /></Protected>} />
      {/* Every employee can open the workbench. The inbox and each action are restricted server-side to the employee currently holding that leave in its post-derived route. */}
      <Route path="/leave-approvals" element={<Protected><LeaveSanctionQueuePage /></Protected>} />
      <Route path="/leave/administration" element={<Protected roles={[]} permissions={['ATTENDANCE_LATE_CONDONATION_VIEW', 'ATTENDANCE_LATE_CONDONATION_APPROVE', 'ATTENDANCE_CL_PENALTY_REVERSE', 'LATE_CONDONATION_VIEW', 'LATE_CONDONATION_PREPARE', 'LATE_CONDONATION_SUBMIT', 'LATE_CONDONATION_HR_REVIEW', 'LATE_CONDONATION_RETURN_TO_MAKER', 'LATE_CONDONATION_FORWARD', 'LATE_CONDONATION_COMPILE', 'LATE_CONDONATION_POST_REVERSAL', 'LATE_CONDONATION_CLOSE_CYCLE', 'LATE_CONDONATION_REPORT']} anyOf><LeaveAdministrationPage /></Protected>} />
      <Route path="/leave/late-condonation" element={<LateCondonationAuthorityPage />} />
      <Route path="/leave/financial-processing" element={<Protected roles={['FINANCE_ADMIN']} permissions={['DISBURSEMENT_PREPARE', 'DISBURSEMENT_AUTHORIZE', 'DISBURSEMENT_REVERSE']} anyOf><LeaveFinancialProcessingPage /></Protected>} />
      <Route path="/attendance/periods" element={<Protected roles={[]} permissions={['ATTENDANCE_PERIOD_VIEW']}><AttendancePeriodPage /></Protected>} />
      <Route path="/attendance/bas-log-import" element={<Protected permissions={['BAS_IMPORT_VIEW']}><BasLogImportPage /></Protected>} />
      <Route path="/attendance/office-concessions" element={<Protected permissions={['ATTENDANCE_OFFICE_CONCESSION_MANAGE']}><OfficeAttendanceConcessionPage /></Protected>} />
      {/* The API returns only the signed-in employee's own designated-approver queue and
          approves only when that employee matches the request's approver.  HoDs therefore do
          not need an HR-admin role merely to reach their queue. */}
      <Route path="/attendance/regularization-approvals" element={<Protected roles={REGULARIZATION_APPROVAL_QUEUE_ROLES}><RegularizationApprovalQueuePage /></Protected>} />
      <Route path="/admin/leave/baseline-takeon" element={<Protected roles={LEAVE_BASELINE_ROLES}><LeaveBaselineTakeOnPage /></Protected>} />
      <Route path="/admin/leave/policy-governance" element={<Protected permissions={['LEAVE_POLICY_VIEW']}><LeavePolicyGovernancePage /></Protected>} />
      <Route path="/admin/personal-file/configuration" element={<Protected permissions={['PERSONAL_FILE_CONFIG_VIEW']}><PersonalFileConfigurationPage /></Protected>} />
      <Route path="/admin/leave/sanction-authority" element={<Protected permissions={['LEAVE_AUTHORITY_RULE_VIEW']}><LeaveSanctionAuthorityPage /></Protected>} />
      <Route path="/admin/reports/alms" element={<Protected roles={ALMS_REPORT_ROLES}><AlmsReportsCenterPage /></Protected>} />
      <Route path="/leave/application-log" element={<Protected><LeaveApplicationLogPage /></Protected>} />
      <Route path="/admin/master/leave-types" element={<Protected roles={HR_ROLES}><LeaveTypeMasterPage /></Protected>} />
      <Route path="/admin/attendance/devices" element={<Protected permissions={['DEVICE_REVIEW_VIEW']}><DeviceMasterPage /></Protected>} />
      <Route path="/admin/attendance/rosters" element={<Protected roles={HR_ROLES}><DutyRosterPage /></Protected>} />
      <Route path="/admin/master/holidays" element={<Protected roles={HR_ROLES}><HolidayMasterPage /></Protected>} />
      <Route path="/admin/master/functional-roles" element={<Protected roles={HR_ROLES}><FunctionalRolesMasterPage /></Protected>} />
      <Route path="/admin/pims/movements" element={<Protected roles={HR_ROLES}><MovementManagementPage /></Protected>} />
      <Route path="/admin/pims/data-verification" element={<Protected permissions={['PIMS_DATA_VERIFY_VIEW']}><PimsDataVerificationPage /></Protected>} />

      {/* POST-05: Post Management workspace — 8 sections, permission-gated via POST_* permissions (hasPermission is any-of, so no anyOf flag needed) */}
      <Route path="/pims/post-management" element={<Protected permissions={['POST_MASTER_VIEW', 'POST_REQUEST_VIEW', 'POST_REQUEST_SUBMIT']}><PostManagementDashboardPage /></Protected>} />
      <Route path="/pims/post-management/register" element={<Protected permissions={['POST_MASTER_VIEW']}><PostRegisterPage /></Protected>} />
      <Route path="/pims/post-management/requests" element={<Protected permissions={['POST_REQUEST_SUBMIT', 'POST_REQUEST_VIEW']}><PostRequestsPage /></Protected>} />
      <Route path="/pims/post-management/reconciliation" element={<Protected permissions={['POST_REQUEST_SUBMIT', 'POST_REQUEST_VIEW', 'POST_FREEZE', 'POST_UNFREEZE']}><ReconciliationHoldsPage /></Protected>} />
      <Route path="/pims/post-management/approvals" element={<Protected permissions={['POST_REQUEST_APPROVE']}><PostApprovalsPage /></Protected>} />
      <Route path="/pims/post-management/incumbency" element={<Protected permissions={['POST_MASTER_VIEW']}><IncumbencyHistoryPage /></Protected>} />
      <Route path="/pims/post-management/audit" element={<Protected permissions={['POST_MASTER_VIEW', 'POST_REPORT_VIEW']}><PostAuditTrailPage /></Protected>} />
      <Route path="/pims/post-management/reports" element={<Protected permissions={['POST_REPORT_VIEW']}><PostReportsPage /></Protected>} />
      <Route path="/pims/post-management/roster-mapping" element={<Protected permissions={['POST_ROSTER_VIEW', 'POST_ROSTER_SUBMIT', 'POST_ROSTER_APPROVE']}><RosterMappingPage /></Protected>} />
      <Route path="/pims/post-management/roster-register" element={<Protected permissions={['POST_ROSTER_VIEW', 'POST_ROSTER_SUBMIT', 'POST_ROSTER_APPROVE']}><RosterRegisterPage /></Protected>} />
      <Route path="/pims/post-management/establishment" element={<Protected permissions={['POST_ROSTER_VIEW', 'POST_ROSTER_SUBMIT', 'POST_ROSTER_APPROVE']}><EstablishmentSummaryPage /></Protected>} />
      <Route path="/pims/post-management/movement-requests" element={<Protected permissions={['POST_MOVEMENT_VIEW', 'POST_MOVEMENT_SUBMIT', 'POST_MOVEMENT_APPROVE']}><MovementRequestPage /></Protected>} />
      <Route path="/pims/post-management/separations" element={<Protected permissions={['WORKFORCE_SEPARATION_VIEW', 'WORKFORCE_SEPARATION_SUBMIT', 'WORKFORCE_SEPARATION_APPROVE']}><SeparationPage /></Protected>} />
      <Route path="/pims/post-management/incumbency-history" element={<Protected permissions={['POST_MOVEMENT_VIEW', 'POST_MOVEMENT_SUBMIT', 'POST_MOVEMENT_APPROVE']}><IncumbencyHistoryPage /></Protected>} />
      <Route path="/pims/post-management/authority" element={<Protected permissions={['POST_AUTHORITY_VIEW', 'POST_AUTHORITY_SUBMIT', 'POST_AUTHORITY_APPROVE']}><PostAuthorityManagementPage /></Protected>} />
      <Route path="/pims/post-management/hierarchy-health" element={<Protected permissions={['POST_REQUEST_VIEW']}><HierarchyHealthPage /></Protected>} />
      <Route path="/pims/post-management/sanctioned-strength" element={<Protected permissions={['POST_ESTABLISHMENT_VIEW', 'POST_ESTABLISHMENT_SUBMIT', 'POST_ESTABLISHMENT_APPROVE']}><SanctionedStrengthPage /></Protected>} />
      <Route path="/pims/post-management/legacy-reconciliation" element={<Protected permissions={['POST_ESTABLISHMENT_VIEW']}><LegacyPostReconciliationPage /></Protected>} />
      <Route path="/pims/post-management/rp-rules" element={<Protected permissions={['POST_RP_VIEW', 'POST_RP_SUBMIT', 'POST_RP_APPROVE']}><RpRulesPage /></Protected>} />
      <Route path="/pims/post-management/rp-eligibility" element={<Protected permissions={['POST_RP_VIEW']}><RpEligibilityPage /></Protected>} />
      <Route path="/pims/post-management/rp-cases" element={<Protected permissions={['POST_RP_CASE_VIEW']}><RpCaseManagementPage /></Protected>} />
      <Route path="/pims/post-management/seniority-registers" element={<Protected permissions={['SENIORITY_VIEW', 'SENIORITY_PREPARE', 'SENIORITY_FINAL_APPROVE']}><SeniorityRegisterPage /></Protected>} />
      <Route path="/pims/post-management/promotion-orders" element={<Protected permissions={['POST_RP_ORDER_VIEW', 'POST_RP_ORDER_CREATE', 'POST_RP_ORDER_APPROVE', 'POST_RP_ORDER_EXECUTE']}><PromotionOrdersPage /></Protected>} />
      <Route path="/pims/post-management/recruitment" element={<Protected permissions={['RECRUITMENT_REQUISITION_VIEW', 'RECRUITMENT_REQUISITION_CREATE']}><RecruitmentPage /></Protected>} />
      <Route path="/ess/data-governance" element={<Protected><PimsDataGovernancePage /></Protected>} />
      <Route path="/ess/personal-file" element={<Protected><PersonalFilePage /></Protected>} />
      <Route path="/personal-file/:employeeId" element={<Protected permissions={['PERSONAL_FILE_VIEW']}><PersonalFilePage /></Protected>} />
      <Route path="/admin/payroll/masters" element={<Protected roles={PAYROLL_MASTER_ROLES}><PayrollMastersPage /></Protected>} />
      {/* HRA Rates is a tab of PayrollMastersPage (?tab= deep-linking, same pattern as MasterDataConsolePage) - this route is just a friendlier bookmarkable alias for it. */}
      <Route path="/admin/payroll/masters/hra-rates" element={<Navigate to="/admin/payroll/masters?tab=hra-rates" replace />} />
      {/* Statutory Parameters is also a tab of PayrollMastersPage - same bookmarkable-alias pattern as HRA Rates above. */}
      <Route path="/admin/payroll/masters/statutory-parameters" element={<Navigate to="/admin/payroll/masters?tab=statutory-parameters" replace />} />
      <Route path="/admin/payroll/masters/da-rates" element={<Navigate to="/da-rates" replace />} />
      <Route path="/hr/nps-declarations" element={<Protected roles={PAYROLL_MASTER_ROLES}><NpsDeclarationDeskPage /></Protected>} />
      <Route path="/admin/payroll/nps-declarations" element={<Protected roles={PAYROLL_MASTER_ROLES}><NpsComplianceDashboardPage /></Protected>} />
      <Route path="/claims-bill-workspace" element={<Protected permissions={CLAIMS_BILL_WORKSPACE_PERMISSIONS}><ClaimsBillWorkspacePage /></Protected>} />
      <Route path="/claims-bill-workspace/cea" element={<Protected permissions={CEA_WORKSPACE_PERMISSIONS}><CeaWorkspacePage /></Protected>} />
      <Route path="/claims-bill-workspace/tada-workspace" element={<Protected><TadaWorkspacePage /></Protected>} />
      <Route path="/claims-bill-workspace/payroll-readiness" element={<Protected permissions={CLAIMS_BILL_WORKSPACE_PERMISSIONS}><PayrollReadinessPage /></Protected>} />
      <Route path="/claims-bill-workspace/payment-ready" element={<Protected permissions={CLAIMS_BILL_WORKSPACE_PERMISSIONS}><PaymentReadyInboxPage /></Protected>} />
      <Route path="/claims-bill-workspace/arrears" element={<Protected permissions={CLAIMS_BILL_WORKSPACE_PERMISSIONS}><ArrearBillLedgerPage /></Protected>} />
      <Route path="/claims-bill-workspace/payroll-batches" element={<Protected permissions={CLAIMS_BILL_WORKSPACE_PERMISSIONS}><ClaimsBillPayrollBatchPage /></Protected>} />
      <Route path="/claims-bill-workspace/payroll-workspace" element={<Protected permissions={CLAIMS_BILL_WORKSPACE_PERMISSIONS}><PayrollWorkspacePage /></Protected>} />
      <Route path="/self-service/nps-declaration" element={<Protected><NpsDeclarationPage /></Protected>} />
      <Route path="/self-service/tax-regime-declaration" element={<Protected><TaxRegimeDeclarationPage /></Protected>} />
      <Route path="/tds-workspace" element={<Protected><TdsWorkspacePage /></Protected>} />
      <Route path="/remittance-workspace" element={<Protected permissions={['REMITTANCE_VIEW', 'REMITTANCE_PAYEE_ENTITLEMENT_VERIFY']}><RemittanceWorkspacePage /></Protected>} />
      <Route path="/self-service/tada-entitlement" element={<Protected><TadaEntitlementPage /></Protected>} />
      <Route path="/self-service/travel-claims" element={<Protected><TravelClaimPortalPage /></Protected>} />
      <Route path="/self-service/travel-claims/:claimId/calculation" element={<Protected><TravelClaimCalculationPage /></Protected>} />
      <Route path="/hr/travel-claims/physical-bill-receipts" element={<Protected permissions={TRAVEL_CLAIM_PHYSICAL_RECEIPT_PERMISSIONS}><TravelClaimPhysicalBillReceiptWorkspacePage /></Protected>} />
      <Route path="/finance/travel-claims" element={<Protected permissions={TRAVEL_CLAIM_FINANCE_PERMISSIONS}><TravelClaimFinanceWorkspacePage /></Protected>} />
      <Route path="/admin/payroll/masters/tada-policy" element={<Protected permissions={['TADA_MASTER_VIEW']}><TadaPolicyGovernancePage /></Protected>} />
      <Route path="/medical-claims/workspace" element={<Protected><MedicalWorkspacePage /></Protected>} />
      <Route path="/apar-cycles" element={<Protected roles={HR_ROLES}><AparCycleManagementPage /></Protected>} />
      <Route path="/migration" element={<Protected roles={HR_ROLES}><LegacyMigrationPage /></Protected>} />
      <Route path="/disciplinary" element={<Protected roles={HR_ROLES}><DisciplinaryTrackerPage /></Protected>} />

      {/* Widened to PAYROLL_MASTER_ROLES (adds HR_ADMIN/HR_ADMIN_BILL) - DaRateHistoryController's GET now also accepts those via PAYROLL_MASTER_VIEW (V203), matching DA Rate Manager's move into the Employee Claims & Bill Workspace. */}
      <Route path="/da-rates" element={<Protected roles={[...FINANCE_ROLES, ...PAYROLL_MASTER_ROLES]}><DaRateHistoryPage /></Protected>} />
      <Route path="/payroll" element={<Protected roles={PAYROLL_BATCH_ROLES}><PayrollRunsPage /></Protected>} />
      <Route path="/payroll/trust/members" element={<Protected roles={CPF_TRUST_ROLES}><CpfMembersListPage /></Protected>} />
      <Route path="/payroll/trust/passbook" element={<Protected roles={CPF_TRUST_ROLES}><CpfPassbookView /></Protected>} />
      <Route path="/payroll/trust/interest-rates" element={<Protected roles={CPF_TRUST_ROLES}><CpfInterestRateEntryPage /></Protected>} />
      <Route path="/payroll/trust/interest-management" element={<Protected roles={CPF_TRUST_ROLES}><CpfInterestManagementPage /></Protected>} />
      <Route path="/payroll/trust/withdrawal-rules" element={<Protected roles={CPF_TRUST_ROLES}><CpfWithdrawalRulesPage /></Protected>} />
      <Route path="/payroll/trust/incoming-transfers" element={<Protected roles={CPF_TRUST_ROLES}><IncomingTransfersPage /></Protected>} />
      <Route path="/payroll/trust/loans" element={<Protected roles={CPF_TRUST_ROLES}><CpfLoansPage /></Protected>} />
      <Route path="/payroll/trust/reports" element={<Protected roles={CPF_TRUST_ROLES}><CpfReportsRegistersPage /></Protected>} />
      <Route path="/admin/cpf/disputes" element={<Protected roles={CPF_TRUST_ROLES}><CpfDisputeAdminPage /></Protected>} />

      {/* LTC-9: Register, Reporting, Audit & Government Rule Administration (V174) */}
      <Route path="/pims/ltc/register" element={<Protected permissions={['LTC_REGISTER_VIEW']}><LtcRegisterPage /></Protected>} />
      <Route path="/pims/ltc/my" element={<Protected permissions={['LTC_APPLICATION_SUBMIT']}><LtcPortalPage /></Protected>} />
      <Route path="/pims/ltc/workbench" element={<Protected permissions={['LTC_APPLICATION_VIEW', 'LTC_APPLICATION_SCRUTINIZE', 'LTC_APPLICATION_SANCTION', 'LTC_APPLICATION_WITHDRAW_APPROVE']} anyOf><LtcWorkbenchPage /></Protected>} />
      <Route path="/pims/ltc/entitlements" element={<Protected permissions={['LTC_ENTITLEMENT_VIEW', 'LTC_ENTITLEMENT_MANAGE']} anyOf><LtcEntitlementManagePage /></Protected>} />
      <Route path="/pims/ltc/reports" element={<Protected permissions={['LTC_REPORT_VIEW']}><LtcReportsDashboardPage /></Protected>} />
      <Route path="/pims/ltc/audit" element={<Protected permissions={['LTC_AUDIT_VIEW']}><LtcAuditPage /></Protected>} />
      <Route path="/pims/ltc/govt-notifications" element={<Protected permissions={['LTC_POLICY_VIEW', 'LTC_GOVT_NOTIFICATION_SUBMIT', 'LTC_GOVT_NOTIFICATION_APPROVE']}><LtcGovtNotificationPage /></Protected>} />

      {/* Basic Pay Management: register/history reach HR_ADMIN_BILL (BASIC_PAY_VIEW, read-only);
          the batch run and its history are HR_ADMIN/HR_ADMIN_PERS only (BASIC_PAY_BATCH_MANAGE). */}
      <Route path="/pims/basic-pay/register" element={<Protected permissions={['BASIC_PAY_VIEW']}><BasicPayRegisterPage /></Protected>} />
      <Route path="/pims/basic-pay/batch" element={<Protected permissions={['BASIC_PAY_BATCH_MANAGE']}><BasicPayIncrementBatchPage /></Protected>} />
      <Route path="/pims/basic-pay/history" element={<Protected permissions={['BASIC_PAY_BATCH_MANAGE']}><BasicPayBatchHistoryPage /></Protected>} />

      {/* Co-operative (JCIECCS) - see nav-config.ts's own comment for why this is four sibling nav
          groups rather than one 3-level "Co-operative" parent; routes are flat here regardless, same
          as every other module in this file. */}
      <Route path="/jcieccs" element={<Protected roles={JCIECCS_ROLES}><JciEccsDashboardPage /></Protected>} />
      <Route path="/jcieccs/members/directory" element={<Protected roles={JCIECCS_ROLES}><MemberDirectoryPage /></Protected>} />
      <Route path="/jcieccs/members/thrift-ledger" element={<Protected roles={JCIECCS_ROLES}><ThriftLedgerPage /></Protected>} />
      <Route path="/jcieccs/members/staging" element={<Protected roles={JCIECCS_MIGRATION_ROLES}><MemberStagingPage /></Protected>} />
      <Route path="/jcieccs/admin/loan-masters" element={<Protected roles={['JCIECCS_ADMIN']}><LoanMasterAdminPage /></Protected>} />
      <Route path="/jcieccs/loans/active" element={<Protected roles={JCIECCS_ROLES}><ActiveLoansPage /></Protected>} />
      <Route path="/jcieccs/loans/apply" element={<Protected roles={JCIECCS_ROLES}><ApplyLoanPage /></Protected>} />
      <Route path="/jcieccs/loans/restructure" element={<Protected roles={JCIECCS_ROLES}><RestructureTopUpPage /></Protected>} />
      <Route path="/jcieccs/loans/requests" element={<Protected roles={JCIECCS_ROLES}><LoanRequestsAdminPage /></Protected>} />
      <Route path="/jcieccs/loans/cash-repayment" element={<Protected roles={JCIECCS_ROLES}><CashRepaymentPage /></Protected>} />
      <Route path="/jcieccs/payroll-recovery/demands" element={<Protected roles={JCIECCS_ROLES}><PayrollDemandsPage /></Protected>} />
      <Route path="/jcieccs/payroll-recovery/reconciliation" element={<Protected roles={JCIECCS_ROLES}><DeductionReconciliationPage /></Protected>} />
      <Route path="/jcieccs/payroll-recovery/audit-trail" element={<Protected roles={JCIECCS_ROLES}><AuditTrailPage /></Protected>} />
      <Route path="/jcieccs/payroll-recovery/integrity-check" element={<Protected roles={JCIECCS_ROLES}><IntegrityCheckPage /></Protected>} />
      <Route path="/jcieccs/settlement/no-dues" element={<Protected roles={JCIECCS_SETTLEMENT_ROLES}><SeparationClearancePage /></Protected>} />

      <Route path="/audit-logs" element={<Protected roles={SUPER_ADMIN_ROLES}><AuditLogViewerPage /></Protected>} />
      {/* Widened from SUPER_ADMIN-only: PostMasterController and every master this console edits (besides states/districts, gated within the page itself) already accept HR_ADMIN at the API level - see nav-config.ts's NAV_ENTRIES comment. */}
      <Route path="/admin/masters" element={<Protected roles={HR_MASTER_DATA_ROLES}><MasterDataConsolePage /></Protected>} />
      <Route path="/admin/posts" element={<Protected roles={HR_ROLES}><PostMasterAdminPage /></Protected>} />
      <Route path="/admin/posts/new" element={<Protected roles={HR_ROLES}><PostMasterAdminPage /></Protected>} />
      <Route path="/admin/states" element={<Protected roles={SUPER_ADMIN_ROLES}><StateMasterPage /></Protected>} />
      <Route path="/admin/districts" element={<Protected roles={SUPER_ADMIN_ROLES}><DistrictMasterPage /></Protected>} />
      <Route path="/admin/regional-offices" element={<Protected roles={SUPER_ADMIN_ROLES}><RoMasterPage /></Protected>} />
      <Route path="/admin/dpcs" element={<Protected roles={SUPER_ADMIN_ROLES}><DpcMasterPage /></Protected>} />

      <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </Suspense>
  )
}

export default App
