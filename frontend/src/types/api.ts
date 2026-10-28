// Hand-written mirrors of the backend's Java DTOs (in.gov.jci.hrms.dto.*).

// --- ALMS Reporting Workbench (AlmsReportController, /api/v1/reports/alms) ---
export interface MusterRollRow {
  employeeId: number
  employeeCode: string
  employeeName: string
  designation: string
  officeName: string
  state: string | null
  dailyPunches: Record<string, string>
  totalCycleDays: number
  presentDays: number
  paidLeaveDays: number
  weeklyOffsAndHolidays: number
  unpaidLwpDays: number
  penaltyDeductionDays: number
  netPayableDays: number
}

export interface PayrollCutoffFeedRow {
  employeeId: number
  employeeCode: string
  employeeName: string
  periodStart: string
  periodEnd: string
  totalCycleDays: number
  payableDays: number
  lwpDays: number
  absentDays: number
  penaltyDays: number
  approvedInServiceElDays: number
  financeOrderRef: string | null
  isLocked: boolean
}

export interface Circular53ComplianceRow {
  employeeId: number
  employeeCode: string
  employeeName: string
  officeName: string
  monthYear: string
  flexGraceCount: number
  concessionLateCount: number
  concessionEarlyCount: number
  thirdStrikeUnregularizedCount: number
  penaltyLeaveDebited: number
}

export interface CcsForm1Transaction {
  fromDate: string
  toDate: string
  type: string
  enjoyableDebited: number
  encashableDebited: number
  orderRef: string | null
}

export interface CcsForm1Response {
  employeeId: number
  employeeCode: string
  employeeName: string
  designation: string
  calendarYear: number
  openingElCredit: number
  advanceElCredit: number
  eolDeduction: number
  availedTransactions: CcsForm1Transaction[]
  closingElCredit: number
  separateElCredit: number
  totalElCredit: number
}

export interface EncashmentRegisterRow {
  applicationNumber: number
  employeeCode: string
  employeeName: string
  encashmentType: string
  qualifyingTenure: string
  daysClaimed: number
  hrApprovedBy: string | null
  hrApprovedAt: string | null
  financeApprovedBy: string | null
  financeApprovedAt: string | null
  financeApprovedByEmployeeId: number | null
  isPayrollEligible: boolean
  serviceBookFolio: number | null
  estimatedAmount: number | null
}
// Field names/shapes are kept in exact sync with those records - see the
// corresponding *.java file noted above each block if the backend changes.

export interface Page<T> {
  content: T[]
  totalElements: number
  totalPages: number
  number: number
  size: number
  first: boolean
  last: boolean
}

// --- Attendance (MobilePunchRequest/Response) ---
export type PunchType = 'IN' | 'OUT'
export type ReviewStatus = 'VALID' | 'FLAGGED_FOR_REVIEW' | 'REJECTED'

export interface MobilePunchRequest {
  /** Optional - MobilePunchController derives it from the JWT's employee_id claim when omitted. */
  employeeId?: number
  punchTime: string
  punchType: PunchType
  latitude: number
  longitude: number
  accuracyMeters: number
  deviceId?: string
  photoS3Key?: string
  /** Stable idempotency key: a retry of the same punch carries the same value and gets the original punch back. */
  clientUuid?: string
}

export interface MobilePunchResponse {
  id: number
  employeeId: number
  employeeCode: string
  punchTime: string
  punchType: PunchType
  latitude: number
  longitude: number
  accuracyMeters: number | null
  isWithinGeofence: boolean
  reviewStatus: ReviewStatus
  deviceId: string | null
  photoS3Key: string | null
  createdAt: string
}

// --- Attendance aggregation engine (AttendanceAggregationController, Phase B/C) ---
// Supersedes the old non-persisted /attendance/my-history view (still a real,
// tested backend endpoint - AttendanceHistoryController/DailyAttendanceSummaryResponse
// on the Java side - just no longer called from this frontend now that
// AttendanceDetailTable renders from the persisted, authoritative engine instead).
// The persisted, authoritative counterpart - one row per evaluated day, with
// the JCI-circular grace/concession pipeline's fine-grained status.
export type AttendanceDetailStatus =
  | 'IN_PROGRESS'
  | 'PRESENT'
  | 'GRACE_APPLIED'
  | 'LATE_SHORT_HOURS'
  | 'REQUIRES_REGULARIZATION'
  | 'UNAUTHORIZED_LATE'
  | 'HALF_DAY_PRESENT'
  | 'HALF_DAY_SHORT'
  | 'HALF_DAY_ABSENT'
  | 'ON_LEAVE'
  | 'HOLIDAY'
  | 'WEEKOFF'
  | 'WORKED_HOLIDAY'
  | 'WORKED_WEEKOFF'
  | 'ABSENT'
  | 'ON_TOUR'

export interface DailyAttendanceDetailResponse {
  date: string
  inTime: string | null
  outTime: string | null
  totalWorkingHours: number | null
  detailStatus: AttendanceDetailStatus
  remarks: string | null
  leaveApplicationId: number | null
  leaveTypeCode: string | null
  tourRequestId: number | null
  tourRequestNumber: string | null
  tourDestination: string | null
}

// --- Employee (PIMS_SPEC.md) ---
export type Salutation = 'MR' | 'MS' | 'MRS' | 'DR'
export type Gender = 'MALE' | 'FEMALE' | 'OTHER' | 'PREFER_NOT_TO_SAY' | 'TRANSGENDER'
export type MaritalStatus = 'SINGLE' | 'MARRIED' | 'WIDOWED' | 'DIVORCED' | 'LEGALLY_SEPARATED' | 'OTHER'
export type BloodGroup = 'A_POSITIVE' | 'A_NEGATIVE' | 'B_POSITIVE' | 'B_NEGATIVE' | 'AB_POSITIVE' | 'AB_NEGATIVE' | 'O_POSITIVE' | 'O_NEGATIVE'
export type EmployeeStatus =
  | 'ACTIVE'
  | 'ON_PROBATION'
  | 'ON_LEAVE'
  | 'SUSPENDED'
  | 'RETIRED'
  | 'RESIGNED'
  | 'DECEASED'
  | 'INACTIVE'
  | 'TERMINATED'

/** PIMS Personal Particulars enhancement (V126) - the 3-state minority model (Spec Section 75). Never independently set - always derived server-side from Religion. */
export type MinorityClassification = 'MINORITY' | 'NON_MINORITY' | 'NOT_DETERMINABLE'

export interface ReligionOption {
  id: number
  code: string
  label: string
  minorityClassification: MinorityClassification
}

export interface LanguageOption {
  id: number
  code: string
  label: string
}

export interface EmployeeResponse {
  id: number
  employeeCode: string
  cpfAcNo: string | null
  /** EPFO Universal Account Number - portable across employers, distinct from cpfAcNo. */
  uanNo: string | null
  salutation: Salutation
  firstName: string
  middleName: string | null
  /** Optional since V146: null when the person has no last name. Compose names with formatEmployeeName() / employeeInitials() (lib/employeeName.ts), never by string concatenation or `lastName[0]`. */
  lastName?: string | null
  fullName: string
  gender: Gender
  dateOfBirth: string
  maritalStatus: MaritalStatus
  bloodGroup: BloodGroup | null
  nationality: string
  motherTongue: string | null
  panNumber: string
  aadhaarRefNumber: string | null
  personalEmail: string
  officialEmail: string | null
  phone: string
  officialMobile: string | null
  dateOfJoining: string
  departmentId: number
  departmentName: string
  designationId: number
  designationTitle: string
  roId: number | null
  roName: string | null
  dpcId: number | null
  dpcName: string | null
  payScaleId: number | null
  payScaleGrade: string | null
  status: EmployeeStatus
  geofenceExempted: boolean
  /** "HEAD_OFFICE" | "REGIONAL_OFFICE" | "WAREHOUSE" | "DPC" | "SUB_DPC" - computed server-side, null if neither RO nor DPC is set. */
  officeType: string | null
  createdAt: string
  updatedAt: string
  /** Only populated by GET /employees/{id} (not the list endpoint, to avoid an N+1 query per row) - drives frontend gating like the ESS Sidebar's e-Service Book link (REGULAR only). */
  employmentCategory: EmploymentCategory | null
  /** Only populated by GET /employees/{id} - DB-trigger-maintained (fn_calculate_jci_superannuation_date, V31/V53), plain ISO like every other date on this DTO (format via formatDate() for display). */
  superannuationDate: string | null
  /** Only populated by GET/PUT /employees/{id} - the employee's active SUBSTANTIVE post_incumbency, if any (see EmployeeService.resolveCurrentPost). */
  postId: number | null
  postCode: string | null
  postTitle: string | null
  /** Pension & Retirement Schemes (V55). A REGULAR employee defaults to NPS; EPS-95 only applies when migrated in from EPS-covered past employment. */
  isNpsEligible: boolean
  isEpsEligible: boolean
  /** Only meaningful (and only ever true) when isEpsEligible is also true - see EmployeeService.applyOptionalFields. */
  isEpsHigherPensionEligible: boolean
  /** NPS Permanent Retirement Account Number (12 digits) - only meaningful when isNpsEligible. */
  pranNumber: string | null
  /**
   * PIMS Personal Particulars enhancement (V126) - restricted personnel data (Spec Section 21-22/43).
   * Null on every row from the broad Employee Directory listing regardless of what's actually
   * recorded; populated only on a single-employee fetch. nationalMinorityClassification is always
   * derived (never an independently editable minority flag).
   */
  religionId: number | null
  religionCode: string | null
  religionLabel: string | null
  nationalMinorityClassification: MinorityClassification | null
  heightFeet: number | null
  heightInches: number | null
  serviceBookNumber: number | null
  motherLanguageId: number | null
  motherLanguageLabel: string | null
  personalMarkOfIdentification: string | null
}

export interface EmployeeRequest {
  salutation: Salutation
  firstName: string
  middleName?: string | null
  /** Optional since V146. */
  lastName?: string | null
  gender: Gender
  dateOfBirth: string
  maritalStatus: MaritalStatus
  bloodGroup?: BloodGroup | null
  nationality: string
  motherTongue?: string | null
  panNumber: string
  /** Employee's real Contributory Provident Fund account number - client-supplied, same as panNumber. */
  cpfAcNo: string
  /** EPFO Universal Account Number (12 digits) - portable across employers, distinct from cpfAcNo. Optional. */
  uanNo?: string | null
  /** Raw 12-digit Aadhaar - the backend masks it to "XXXX-XXXX-1234" before storing. */
  aadhaarNumber?: string | null
  personalEmail: string
  officialEmail?: string | null
  phone: string
  officialMobile?: string | null
  dateOfJoining: string
  departmentId: number
  designationId: number
  roId?: number | null
  dpcId?: number | null
  payScaleId?: number | null
  status: EmployeeStatus
  geofenceExempted: boolean
  /** Sanctioned Post (post_master) assignment - null means "no change" on create and "release the current post" on update. See EmployeeService.syncPostAssignment. */
  postId?: number | null
  /** Pension & Retirement Schemes (V55) - defaults true when omitted (CPSE Defined Contribution / NPS). */
  isNpsEligible?: boolean | null
  /** Defaults false when omitted (EPS-95/EPFO only applies to employees migrated in from EPS-covered past employment). */
  isEpsEligible?: boolean | null
  /** Force-cleared to false server-side whenever isEpsEligible is false - see EmployeeService.applyOptionalFields. */
  isEpsHigherPensionEligible?: boolean | null
  /** NPS Permanent Retirement Account Number (12 digits) - only meaningful when isNpsEligible. */
  pranNumber?: string | null
  /** Controlled dropdown (religion_master, V126) - authoritative. */
  religionId?: number | null
  heightFeet?: number | null
  heightInches?: number | null
  serviceBookNumber?: number | null
  /** Controlled dropdown (language_master, V126) - authoritative; distinct from the legacy free-text motherTongue above. */
  motherLanguageId?: number | null
  personalMarkOfIdentification?: string | null
}

// --- Employee Address (EmployeeAddressController, PIMS_SPEC.md Step 2) ---
export type AddressType = 'PERMANENT' | 'PRESENT' | 'COMMUNICATION'

export interface EmployeeAddressRequest {
  addressType: AddressType
  addressLine1: string
  addressLine2?: string | null
  postOffice?: string | null
  policeStation?: string | null
  city: string
  district: string
  state: string
  pinCode: string
}

export interface EmployeeAddressResponse extends EmployeeAddressRequest {
  id: number
  employeeId: number
}

// --- Employee Bank Account (EmployeeBankAccountController, PIMS_SPEC.md Step 3, SCD Type-2) ---
export type BankAccountType = 'SAVINGS' | 'CURRENT' | 'SALARY'
export type BankAccountStatus = 'PENDING_VERIFICATION' | 'ACTIVE' | 'HISTORICAL' | 'REJECTED'

export interface EmployeeBankAccountRequest {
  bankName: string
  bankBranch: string
  bankAccountNumber: string
  reenterBankAccountNumber: string
  bankIfsc: string
  cancelledChequeS3Key?: string | null
}

export interface EmployeeBankAccountResponse {
  id: number
  employeeId: number
  bankName: string
  bankBranch: string
  bankAccountNumber: string
  bankIfsc: string
  accountType: BankAccountType
  primaryDisbursal: boolean
  status: BankAccountStatus
  effectiveFrom: string
  effectiveTo: string | null
  reason?: string | null
  requestedById?: number | null
  verifiedBy?: string | null
  verifiedAt?: string | null
  scrutinizedById?: number | null
  scrutinizedAt?: string | null
  scrutinyRemarks?: string | null
  rejectionRemarks?: string | null
  version?: number | null
}

export interface PermanentAddressProofUploadResponse { documentId: number; originalFileName: string; mimeType: string }
export interface PermanentAddressChangeRequest { id: number; requestNumber: string; employeeId: number; employeeName: string; currentAddress: EmployeeAddressResponse | null; proposedAddress: EmployeeAddressRequest; reason: string; evidenceDocumentId: number; evidenceFileName: string; evidenceMimeType: string; status: 'PENDING' | 'APPROVED' | 'REJECTED' | 'WITHDRAWN'; raisedAt: string; reviewedById: number | null; reviewedAt: string | null; reviewRemarks: string | null; version: number }

export interface BankAccountChangeRequestSubmission extends EmployeeBankAccountRequest { reason: string }
export interface BankAccountChangeRequestSummary { id: number; employeeId: number; employeeName: string; bankName: string; maskedAccountNumber: string; status: BankAccountStatus; reason: string; createdAt: string; scrutinizedById: number | null; scrutinizedAt: string | null }

export type PersonnelChangeRequestStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'WITHDRAWN'

export interface QualificationChangeRequestResponse {
  id: number; requestNumber: string; employeeId: number; employeeName: string; requestType: 'ADD' | 'CORRECT'; existingQualificationId: number | null
  currentSnapshot: QualificationResponse | null; requestedPayload: QualificationRequest; reason: string; status: PersonnelChangeRequestStatus
  reviewRemarks: string | null; raisedAt: string; reviewedAt: string | null; version: number
}

export interface FamilyNomineeChangeRequestResponse {
  id: number; requestNumber: string; employeeId: number; employeeName: string
  currentSnapshot: EmployeeFamilyNomineeCompositeResponse; requestedPayload: EmployeeFamilyNomineeCompositeRequest
  reason: string; status: PersonnelChangeRequestStatus; raisedAt: string; reviewedAt: string | null; reviewRemarks: string | null; version: number
}

export interface QualificationChangeRequestCreateRequest {
  requestType: 'ADD' | 'CORRECT'; existingQualificationId: number | null; payload: QualificationRequest; reason: string
  evidenceS3Key?: string | null; evidenceOriginalFilename?: string | null
}

// --- Qualifications (EmployeeQualificationController, PIMS_SPEC.md Step 4) ---
export type QualificationLevel =
  | 'TENTH_SECONDARY'
  | 'TWELFTH_HIGHER_SECONDARY'
  | 'DIPLOMA'
  | 'GRADUATION'
  | 'POST_GRADUATION'
  | 'DOCTORATE_PHD'
  | 'PROFESSIONAL_CERTIFICATION'
  | 'CA_CMA_CS'
  | 'OTHER'
export type DivisionClass = 'DISTINCTION' | 'FIRST_CLASS' | 'SECOND_CLASS' | 'PASS_CLASS' | 'GRADE_A' | 'GRADE_B' | 'GRADE_C'
export type CourseType = 'FULL_TIME' | 'PART_TIME' | 'DISTANCE_CORRESPONDENCE' | 'ONLINE' | 'PRIVATE'

export interface QualificationRequest {
  qualificationLevel: QualificationLevel
  degreeTitle: string
  specialization?: string | null
  boardUniversity: string
  institutionName?: string | null
  passingYear: number
  percentageCgpa?: number | null
  divisionClass?: DivisionClass | null
  courseType: CourseType
  highestQualification: boolean
  certificateDocumentS3Key?: string | null
}

export interface QualificationResponse extends QualificationRequest {
  id: number
  employeeId: number
  verified: boolean
  verifiedBy: string | null
  verifiedAt: string | null
}

// --- Past Service Records (EmployeePastServiceRecordController, PIMS_SPEC.md Step 5) ---
export type PastServiceOrganizationType =
  | 'CENTRAL_GOVT'
  | 'STATE_GOVT'
  | 'CENTRAL_PSU'
  | 'STATE_PSU'
  | 'AUTONOMOUS_BODY'
  | 'DEFENCE_ARMY_NAVY_AIRFORCE'
  | 'PRIVATE_SECTOR'
  | 'PSB'
  | 'PSI'
  | 'OTHER'
export type PastServicePayScalePattern = 'IDA' | 'CDA' | 'CONSOLIDATED' | 'OTHER'

export interface PastServiceRecordRequest {
  organizationName: string
  organizationType: PastServiceOrganizationType
  designationHeld: string
  fromDate: string
  toDate: string
  lastPayScalePattern?: PastServicePayScalePattern | null
  lastDrawnBasic?: number | null
  lastDrawnGross?: number | null
  qualifyingForPensionGratuity: boolean
  qualifyingServiceOrderRef?: string | null
  reasonForLeaving?: string | null
  experienceCertificateS3Key?: string | null
  relievingNocDocumentS3Key?: string | null
}

export interface PastServiceRecordResponse extends PastServiceRecordRequest {
  id: number
  employeeId: number
  totalServiceDays: number | null
  verified: boolean
  verifiedBy: string | null
  verifiedAt: string | null
}

// --- Onboarding wizard (EmployeeOnboardingController, PIMS_SPEC.md Features 3 & 4) ---
export type OnboardingStatus = 'IN_PROGRESS' | 'SUBMITTED' | 'CANCELLED'
export type EmploymentCategory = 'REGULAR' | 'CASUAL' | 'CONTRACTUAL' | 'OUTSOURCED'
export type RecruitmentMode = 'DIRECT_RECRUITMENT' | 'PROMOTION' | 'DEPUTATION' | 'COMPASSIONATE' | 'ABSORPTION'
/** REGULAR only - which half-year cycle this employee's future annual increments fall on (regular_pay_fixations.increment_cycle, V50). */
export type IncrementCycle = 'JULY' | 'JANUARY'
export type SalaryBreakdownHeadType = 'EARNING' | 'DEDUCTION' | 'EMPLOYER_STATUTORY' | 'VENDOR_FEE'
export type DocumentCategory =
  | 'PHOTO'
  | 'SIGNATURE'
  | 'PAN_CARD'
  | 'AADHAAR'
  | 'CASTE_CERT'
  | 'PWBD_CERT'
  | 'APPOINTMENT_ORDER'
  | 'JOINING_REPORT'
  | 'SERVICE_BOOK_SCAN'
  | 'APAR'
  | 'DISCIPLINARY'
  | 'OTHER'

export interface OnboardingPersonalDetailsRequest {
  salutation: Salutation
  firstName: string
  middleName?: string | null
  /** Optional since V146. */
  lastName?: string | null
  gender: Gender
  dateOfBirth: string
  maritalStatus: MaritalStatus
  bloodGroup?: BloodGroup | null
  nationality: string
  motherTongue?: string | null
  panNumber: string
  cpfAcNo: string
  uanNo?: string | null
  aadhaarNumber?: string | null
  personalEmail: string
  officialEmail?: string | null
  phone: string
  officialMobile?: string | null
  religionId?: number | null
  motherLanguageId?: number | null
  heightFeet?: number | null
  heightInches?: number | null
  personalMarkOfIdentification?: string | null
}

export interface OutsourcedSalaryBreakdownEntry {
  headCode: string
  headName: string
  headType: SalaryBreakdownHeadType
  amount: number
}

export interface OnboardingEmploymentStepRequest {
  employmentCategory: EmploymentCategory
  departmentId?: number | null
  designationId?: number | null
  // REGULAR
  postId?: number | null
  payScaleId?: number | null
  regularBasicPay?: number | null
  // CASUAL
  dailyWageRate?: number | null
  wageRevisionOrderNo?: string | null
  // CONTRACTUAL
  fixedLumpSumMonthly?: number | null
  contractStartDate?: string | null
  contractEndDate?: string | null
  contractRefOrder?: string | null
  // OUTSOURCED
  vendorId?: number | null
  monthlyCtc?: number | null
  billingRateMonthly?: number | null
  agencyEmployeeId?: string | null
  ctcBreakdown?: OutsourcedSalaryBreakdownEntry[] | null
  /** Optional additive link into grade_scale_master (V48/V49) - see OnboardingEmploymentStepRequest.scaleCode's backend javadoc. */
  scaleCode?: string | null
  /** REGULAR only - defaults JULY server-side when null. */
  incrementCycle?: IncrementCycle | null
  // Pension & Retirement Schemes (V55)
  isNpsEligible?: boolean | null
  isEpsEligible?: boolean | null
  isEpsHigherPensionEligible?: boolean | null
  pranNumber?: string | null
  // Recruitment metadata
  dateOfJoiningPsu: string
  recruitmentYear: number
  recruitmentMode: RecruitmentMode
  selectionMethod: string
  recruitmentAgency?: string | null
  advertisementNo?: string | null
  appointmentLetterNo: string
  appointmentLetterDate: string
  offerLetterDate?: string | null
  joiningLetterDate: string
}

export interface OnboardingDependentEntry {
  name: string
  relationship: string
  dateOfBirth?: string | null
  isDependent: boolean
  isCoveredMedical: boolean
}

export interface OnboardingNomineeEntry {
  name: string
  relationship: string
  sharePercentage: number
  /** Free text - typically "PF" / "Gratuity" / "NPS"; shares within each group must sum to exactly 100. */
  nomineeFor: string
}

export interface OnboardingFamilyStepRequest {
  fatherName: string
  motherName?: string | null
  spouseName?: string | null
  spouseDob?: string | null
  dependents?: OnboardingDependentEntry[] | null
  nominees?: OnboardingNomineeEntry[] | null
}

export interface OnboardingDocumentEntry {
  documentCategory: DocumentCategory
  documentTitle: string
  fileS3Key: string
  mimeType?: string | null
}

// --- Family / Dependents / Nominees for an already-onboarded employee (EmployeeFamilyController, EmployeeDependentController, EmployeeNomineeController) ---
export type FamilyRelationshipType = 'FATHER' | 'MOTHER' | 'SPOUSE' | 'SON' | 'DAUGHTER'
export type NominationType = 'PF' | 'GRATUITY'
export type CeaEligibilityStatus = 'ELIGIBLE_STANDARD' | 'ELIGIBLE_DIVYANG' | 'INELIGIBLE_OVERAGE'

export interface FamilyDetailsRequest {
  fatherName: string
  motherName?: string | null
  spouseName?: string | null
  spouseDob?: string | null
}

export interface FamilyDetailsResponse extends FamilyDetailsRequest {
  id: number
  employeeId: number
  dependentCount: number
}

export interface DependentRequest {
  employeeId: number
  name: string
  relationship: FamilyRelationshipType
  dateOfBirth?: string | null
  isDependent: boolean
  isCoveredMedical: boolean
  gender?: Gender | null
  isDivyang: boolean
  disabilityPercentage?: number | null
  isMultipleBirthSecondDelivery: boolean
}

export interface DependentResponse extends DependentRequest {
  id: number
  /** Computed server-side; null unless relationship is SON/DAUGHTER. */
  ceaEligibility: CeaEligibilityStatus | null
  createdAt: string
  updatedAt: string
}

export interface NomineeRequest {
  employeeId: number
  name: string
  relationship: FamilyRelationshipType
  sharePercentage: number
  nomineeFor: NominationType
  /** When set, name/relationship above are ignored server-side and derived from this Family Register row instead. */
  dependentId?: number | null
}

export interface NomineeResponse extends NomineeRequest {
  id: number
  dependentDateOfBirth?: string | null
  createdAt: string
  updatedAt: string
}

// --- Family & Nominees edit tab composite (EmployeeFamilyNomineeCompositeController) - the single
// "Save Changes" payload replacing the old separate family/dependent/nominee save actions. ---
export interface CompositeDependentEntry {
  /** Stable per-row key: the dependent's own id as a string for an existing row, or a UI-generated temp key (e.g. "new-1") for a row added this session - CompositeNomineeEntry.dependentClientKey references this. */
  clientKey: string
  id?: number | null
  name: string
  relationship: FamilyRelationshipType
  dateOfBirth: string
  gender?: Gender | null
  isDependent: boolean
  isCoveredMedical: boolean
  isDivyang: boolean
  disabilityPercentage?: number | null
  isMultipleBirthSecondDelivery: boolean
}

export interface CompositeNomineeEntry {
  id?: number | null
  dependentClientKey: string
  sharePercentage: number
}

/** fatherName/motherName/spouseName/spouseDob are no longer sent directly - the backend derives employee_family_details' own columns from whichever FATHER/MOTHER/SPOUSE row is present in `dependents` (the top-of-tab inputs for them were redundant with the register and have been removed). */
export interface EmployeeFamilyNomineeCompositeRequest {
  dependents: CompositeDependentEntry[]
  pfNominees: CompositeNomineeEntry[]
  gratuityNominees: CompositeNomineeEntry[]
}

export interface EmployeeFamilyNomineeCompositeResponse {
  family: FamilyDetailsResponse | null
  dependents: DependentResponse[]
  pfNominees: NomineeResponse[]
  gratuityNominees: NomineeResponse[]
}

// --- CEA / Hostel Subsidy claims (CeaClaimController) - 7-tab workspace (V263-V265) ---
export type CeaClaimType = 'CEA' | 'HOSTEL_SUBSIDY'
export type CeaClaimStatus = 'SUBMITTED' | 'VERIFIED' | 'BILL_PASSED' | 'DISBURSED' | 'REJECTED'
export type CeaClaimDocumentType = 'SCHOOL_CERTIFICATE' | 'FEE_RECEIPT' | 'HOSTEL_CERTIFICATE' | 'OTHER'
export type CeaClaimActionType = 'SUBMIT' | 'DOCUMENT_UPLOAD' | 'HR_VERIFY' | 'HR_REJECT' | 'FINANCE_SANCTION' | 'FINANCE_REJECT' | 'PAYROLL_PICKUP'

/** claimNo is client-supplied (office-assigned convention, same as MovementOrderCreateRequest.orderRefNo). Sent as the "request" JSON part of a multipart POST alongside the "files"/"documentTypes" parts - see submitCeaClaim() in CeaWorkspace's shared API helpers. */
export interface CeaClaimSubmitRequest {
  claimNo: string
  dependentId: number
  academicYear: string
  claimType: CeaClaimType
  schoolName: string
  schoolRegNo?: string | null
  standardClass: string
  periodFrom: string
  periodTo: string
  claimedAmount: number
  supportingDocRef?: string | null
  /** Required attestation: "the same benefit has not been claimed for this child and period by my spouse." */
  spousalDeclarationAccepted: boolean
}

export interface CeaClaimDocumentResponse {
  id: number
  claimId: number
  documentType: CeaClaimDocumentType
  employeeDocumentId: number
  originalFilename: string | null
  mimeType: string | null
  fileSizeBytes: number | null
  /** IST-formatted (dd-MM-yyyy HH:mm:ss) by the backend. */
  uploadedAt: string
  uploadedByEmployeeCode: string
}

export interface CeaClaimResponse {
  id: number
  claimNo: string
  employeeId: number
  employeeCode: string
  fullName: string
  dependentId: number
  dependentName: string
  academicYear: string
  claimType: CeaClaimType
  schoolName: string
  schoolRegNo: string | null
  standardClass: string
  periodFrom: string
  periodTo: string
  claimedAmount: number
  admissibleAmount: number
  passedAmount: number | null
  claimStatus: CeaClaimStatus
  verifiedByOfficerId: number | null
  verifiedAt: string | null
  sanctionOrderNo: string | null
  sanctionDate: string | null
  sanctionedByOfficerId: number | null
  billNo: string | null
  billDate: string | null
  passedByOfficerId: number | null
  passedAt: string | null
  isPayrollProcessed: boolean
  payrollBatchId: number | null
  /** True once picked up into a payroll batch - distinct from disbursedAt (only set once that batch is actually disbursed/paid). */
  payrollInclusion: boolean
  disbursedAt: string | null
  supportingDocRef: string | null
  spousalDeclarationAccepted: boolean
  rejectionReason: string | null
  documents: CeaClaimDocumentResponse[]
  createdAt: string
  updatedAt: string
}

/** adjustedAdmissibleAmount is optional - null keeps the amount computed at submission time. remarks is optional officer remarks recorded on the audit trail. */
export interface CeaClaimVerifyRequest {
  adjustedAdmissibleAmount?: number | null
  remarks?: string | null
}

export interface CeaClaimBillPassRequest {
  passedAmount: number
  billNo: string
  billDate: string
  sanctionOrderNo: string
  sanctionDate: string
  remarks?: string | null
}

export interface CeaClaimRejectRequest {
  reason: string
}

/** One entry in a claim's Claim Log & Trail / Claim Register audit logbook. actorRole is derived server-side from actionType (the capacity acted in, not the actor's current RBAC roles). */
export interface CeaClaimActionResponse {
  id: number
  actionType: CeaClaimActionType
  actorFullName: string
  actorEmployeeCode: string
  actorRole: string
  fromStatus: CeaClaimStatus | null
  toStatus: CeaClaimStatus | null
  claimedAmount: number | null
  admissibleAmount: number | null
  passedAmount: number | null
  remarks: string | null
  /** IST-formatted (dd-MM-yyyy HH:mm:ss) by the backend. */
  actedAt: string
}

/** Dashboard tab counts/totals - one shape for both the self-service and admin dashboard endpoints. */
export interface CeaClaimDashboardResponse {
  submittedCount: number
  verifiedCount: number
  awaitingPayrollCount: number
  disbursedCount: number
  totalClaimedAmount: number
  totalSanctionedAmount: number
}

/** Employee Eligibility tab: one dependent's Family Register particulars plus their claims for the requested academic year. */
export interface CeaEligibilityItemResponse {
  dependent: DependentResponse
  academicYear: string
  claimsForAcademicYear: CeaClaimResponse[]
}

/** Employee Claim Form's live "provisional admissibility" preview - computed server-side from the same statutory rates as the real submission. */
export interface CeaProvisionalAdmissibilityResponse {
  admissibleAmount: number
  monthlyRate: number
  totalMonths: number
  basis: string
}

/** Claim Register tab: filtered claim list plus totals for the footer row. */
export interface CeaClaimRegisterResponse {
  claims: CeaClaimResponse[]
  totalCount: number
  totalClaimedAmount: number
  totalAdmissibleAmount: number
  totalSanctionedAmount: number
}

// --- Social Profile / Reservation Data (operational-features task, Section 1) ---
export type SocialCategory = 'GEN' | 'SC' | 'ST' | 'OBC_NCL' | 'EWS' | 'OTHER'

/**
 * PIMS Personal Particulars Phase 2 (V127): the 5 approved certified-
 * disability-percentage bands - always DERIVED server-side from the exact
 * certified percentage, never independently editable (Spec Section 85/87).
 */
export type DisabilityPercentageBand = 'PCT_40_49' | 'PCT_50_59' | 'PCT_60_69' | 'PCT_70_79' | 'PCT_80_PLUS'

/**
 * V146: the two-value band chosen on Onboarding / Edit Employee (authoritative going forward). Double TA eligibility is derived from it
 * server-side ({@link SocialProfileResponse.doubleTaEligible}) and is never a request field.
 */
export type DisabilityBand = 'BELOW_40' | 'AT_LEAST_40'

export interface DisabilityTypeOption {
  id: number
  code: string
  label: string
}

export interface SocialProfileRequest {
  socialCategory: SocialCategory
  subCasteCommunity?: string | null
  isPwbd: boolean
  /** Legacy free-text channel (V31) - accepted for backward compatibility only; the frontend sends disabilityTypeId, not this. */
  disabilityType?: string | null
  /** Controlled dropdown selection (disability_type_master; the four current types VH/HH/OH/MH) - authoritative. */
  disabilityTypeId?: number | null
  /** LEGACY, ignored by the server since V146 - the certified percentage is preserved as recorded and is no longer written from these forms. */
  disabilityPercentage?: number | null
  isExServiceman: boolean
  isEws: boolean
  /** Required when isPwbd. */
  disabilityBand?: DisabilityBand | null
  /** Unique Disability ID - required when isPwbd; the server upper-cases it. */
  udid?: string | null
}

export interface SocialProfileResponse {
  id: number
  employeeId: number
  socialCategory: SocialCategory
  subCasteCommunity?: string | null
  isPwbd: boolean
  disabilityType?: string | null
  disabilityTypeId?: number | null
  disabilityTypeCode?: string | null
  disabilityTypeLabel?: string | null
  disabilityPercentage?: number | null
  disabilityPercentageBand?: DisabilityPercentageBand | null
  isExServiceman: boolean
  isEws: boolean
  /** V146 - stored band, else derived from a historical certified percentage. */
  disabilityBand?: DisabilityBand | null
  /** V146 - server-derived, read-only Double TA eligibility. */
  doubleTaEligible?: boolean
  /** V146 - sensitive; present only on the single-employee HR read. */
  udid?: string | null
  /** V146 - an explicit band disagrees with the band the historical certified percentage would give (flagged for HR, never auto-corrected). */
  legacyPercentageConflict?: boolean
  /** V146 - false when the recorded type is a retired category HR has not yet confirmed or replaced. */
  disabilityTypeActive?: boolean
  /** V146 - HR-approved suggested replacement code (VH/HH/MH) for a retired type; never applied automatically. */
  suggestedDisabilityTypeCode?: string | null
  /** V146 - disability declared but no UDID recorded yet. */
  udidMissing?: boolean
}

export interface OnboardingSocialProfileRequest {
  socialCategory: SocialCategory
  subCasteCommunity?: string | null
  isPwbd: boolean
  disabilityType?: string | null
  disabilityTypeId?: number | null
  /** LEGACY, ignored by the server since V146. */
  disabilityPercentage?: number | null
  isExServiceman: boolean
  isEws: boolean
  disabilityBand?: DisabilityBand | null
  udid?: string | null
}

// --- Personal Particulars Change Requests (EWS / Ex-Servicemen / Disability / Religion / Mother Language) ---
export type PersonalParticularType = 'EWS' | 'EX_SERVICEMEN' | 'DISABILITY_PARTICULARS' | 'RELIGION' | 'MOTHER_LANGUAGE'
export type PersonalParticularsChangeRequestStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'WITHDRAWN'

export interface PersonalParticularsSnapshot {
  ews: boolean | null
  exServiceman: boolean | null
  isPwbd: boolean | null
  disabilityTypeId: number | null
  disabilityTypeCode: string | null
  disabilityTypeLabel: string | null
  disabilityPercentage: number | null
  disabilityPercentageBand: DisabilityPercentageBand | null
  /** RELIGION (V128) - nationalMinorityClassification is always derived, display-only, never itself a requested value. */
  religionId: number | null
  religionCode: string | null
  religionLabel: string | null
  nationalMinorityClassification: MinorityClassification | null
  /** MOTHER_LANGUAGE (V128). */
  motherLanguageId: number | null
  motherLanguageLabel: string | null
}

export interface PersonalParticularsChangeRequestCreateRequest {
  particularType: PersonalParticularType
  requestedEws?: boolean | null
  requestedExServiceman?: boolean | null
  requestedIsPwbd?: boolean | null
  requestedDisabilityTypeId?: number | null
  requestedDisabilityPercentage?: number | null
  /** RELIGION only (V128). */
  requestedReligionId?: number | null
  /** MOTHER_LANGUAGE only (V128). */
  requestedMotherLanguageId?: number | null
  reason: string
  attachmentS3Key?: string | null
  attachmentOriginalFilename?: string | null
}

export interface PersonalParticularsChangeRequestReviewRequest {
  remarks?: string | null
  expectedVersion?: number | null
}

export interface PersonalParticularsChangeRequestResponse {
  id: number
  requestNumber: string
  employeeId: number
  employeeName: string
  particularType: PersonalParticularType
  status: PersonalParticularsChangeRequestStatus
  currentSnapshot: PersonalParticularsSnapshot
  requestedValues: PersonalParticularsSnapshot
  reason: string
  attachmentS3Key?: string | null
  attachmentOriginalFilename?: string | null
  raisedById: number
  raisedAt: string
  reviewedById?: number | null
  reviewedAt?: string | null
  reviewRemarks?: string | null
  version: number
}

export interface OnboardingDraftUpsertRequest {
  draftId: number | null
  currentStep?: number | null
  personal?: OnboardingPersonalDetailsRequest | null
  presentAddress?: EmployeeAddressRequest | null
  permanentAddress?: EmployeeAddressRequest | null
  permanentSameAsPresent?: boolean | null
  banking?: EmployeeBankAccountRequest | null
  qualifications?: QualificationRequest[] | null
  pastServiceRecords?: PastServiceRecordRequest[] | null
  employment?: OnboardingEmploymentStepRequest | null
  family?: OnboardingFamilyStepRequest | null
  documents?: OnboardingDocumentEntry[] | null
  socialProfile?: OnboardingSocialProfileRequest | null
}

export interface OnboardingDraftResponse {
  id: number
  draftCode: string
  employeeCode: string
  currentStep: number
  status: OnboardingStatus
  completionPercentage: number
  personal: OnboardingPersonalDetailsRequest | null
  presentAddress: EmployeeAddressRequest | null
  permanentAddress: EmployeeAddressRequest | null
  permanentSameAsPresent: boolean | null
  banking: EmployeeBankAccountRequest | null
  qualifications: QualificationRequest[] | null
  pastServiceRecords: PastServiceRecordRequest[] | null
  employment: OnboardingEmploymentStepRequest | null
  family: OnboardingFamilyStepRequest | null
  documents: OnboardingDocumentEntry[] | null
  socialProfile: OnboardingSocialProfileRequest | null
  submittedEmployeeId: number | null
  createdAt: string
  updatedAt: string
  submittedAt: string | null
}

export interface OnboardingSubmitResponse {
  draftId: number
  draftCode: string
  employeeId: number
  employeeCode: string
}

// --- Post Master (PostMasterController, PIMS_SPEC.md Feature 2) ---
export type VacancyStatus = 'VACANT' | 'OCCUPIED' | 'FROZEN' | 'ABOLISHED' | 'APPROVED_PENDING'

// --- Post Management business selectors (PostManagementLookupController) ---
/** Why a screen wants a post: the server fixes the permission and eligible seat statuses from this. */
export type PostLookupPurpose =
  | 'MOVEMENT_DESTINATION_SUBSTANTIVE'
  | 'MOVEMENT_DESTINATION_NON_SUBSTANTIVE'
  | 'MOVEMENT_SOURCE'
  | 'RECON_HOLD'
  | 'ROSTER_MAPPING'
  | 'IDENTITY_CHANGE'
  | 'HISTORY_ROSTER'
  | 'HISTORY_POSTING'
  | 'AUTHORITY_CONFIGURATION'
  | 'AUTHORITY_HISTORY'
  | 'HIERARCHY_LINK'

export type EmployeeLookupPurpose = 'MOVEMENT' | 'HISTORY_POSTING' | 'LIAISON_OFFICER'

/** GET /v1/post-management/lookups/{departments,designations,regional-offices,dpcs} - AG-01: master-data choices for the post-request form, id + label only. */
export interface PostMasterDataOption {
  id: number
  label: string
}

/** GET /v1/post-management/lookups/grade-scales */
export interface PostGradeScaleOption {
  scaleCode: string
  label: string
}

/** GET /v1/post-management/lookups/posts - `id` is the internal key sent back to workflow APIs; never shown to a user. */
export interface PostLookupResult {
  id: number
  postNumber: string | null
  businessPostCode: string | null
  legacyPostCode: string | null
  title: string
  departmentName: string
  designationTitle: string
  vacancyStatus: VacancyStatus
  incumbent: { employeeCode: string; employeeName: string } | null
}

/** GET /v1/post-management/lookups/employees - identity only; `id` is the internal key sent back to workflow APIs. */
export interface EmployeeLookupResult {
  id: number
  employeeCode: string
  fullName: string
  designationTitle: string | null
  currentPost: { postId: number; businessPostCode: string | null; title: string } | null
}

export interface PostMasterResponse {
  id: number
  postCode: string
  postNumber: string | null
  businessPostCode: string | null
  legacyPostCode: string | null
  title: string
  departmentId: number
  departmentName: string
  designationId: number
  designationTitle: string
  roId: number | null
  roName: string | null
  dpcId: number | null
  dpcName: string | null
  operationalReportingPostId: number | null
  operationalReportingPostTitle: string | null
  administrativeReportingPostId: number | null
  administrativeReportingPostTitle: string | null
  acceptingAuthorityPostId: number | null
  acceptingAuthorityPostTitle: string | null
  vacancyStatus: VacancyStatus
  isBudgeted: boolean
  active: boolean
  activeReconciliationRequestId: number | null
  createdAt: string
  updatedAt: string
}

export interface PostMasterRequest {
  postCode: string
  title: string
  departmentId: number
  designationId: number
  roId?: number | null
  dpcId?: number | null
  operationalReportingPostId?: number | null
  administrativeReportingPostId?: number | null
  acceptingAuthorityPostId?: number | null
  isBudgeted: boolean
  active: boolean
}

export interface PostStatusUpdateRequest {
  targetStatus: VacancyStatus
  remark?: string | null
}

export type AssignmentType = 'SUBSTANTIVE' | 'ADDITIONAL_CHARGE' | 'ACTING' | 'LOOK_AFTER'

export interface PostIncumbencyResponse {
  id: number
  postId: number
  postCode: string
  employeeId: number
  employeeCode: string
  employeeName: string | null
  postTitle: string | null
  businessPostCode: string | null
  assignmentType: AssignmentType
  startDate: string
  endDate: string | null
  orderReference: string | null
  active: boolean
  createdAt: string
  updatedAt: string
}

export interface PostInventorySummaryResponse {
  totalSanctioned: number
  occupied: number
  vacant: number
  frozen: number
  abolished: number
}

/** POST /api/v1/posts/:id/incumbency - Dual/Additional Charge assignment (operational-features task, Section 2). */
export interface AssignIncumbencyRequest {
  employeeId: number
  assignmentType: AssignmentType
  startDate: string
  orderReference?: string | null
  orderDate?: string | null
}

// --- Post Management Dashboard (POST-05) ---
export interface PostManagementDashboardResponse {
  totalSanctioned: number
  occupied: number
  vacant: number
  frozen: number
  abolished: number
  pendingCreationRequests: number
  pendingReconApprovals: number
}

// --- POST-02: Post Creation / Identity Requests ---
export type PostCreationRequestStatus = 'PENDING_APPROVAL' | 'APPROVED' | 'REJECTED' | 'WITHDRAWN'
export type PostCreationRequestType = 'CREATE_POST' | 'IDENTITY_CHANGE'

export interface PostCreationRequestResponse {
  id: number
  requestNumber: string
  requestType: PostCreationRequestType
  status: PostCreationRequestStatus
  targetPostId: number | null
  targetPostNumber: string | null
  proposedTitle: string | null
  proposedDepartmentId: number | null
  proposedDepartmentName: string | null
  proposedDesignationId: number | null
  proposedDesignationTitle: string | null
  proposedRoId: number | null
  proposedRoName: string | null
  proposedDpcId: number | null
  proposedDpcName: string | null
  proposedUnitSegment: string | null
  proposedGradeSegment: string | null
  proposedBudgeted: boolean
  effectiveFrom: string | null
  orderReference: string | null
  reason: string | null
  submittedBy: string | null
  submittedAt: string | null
  reviewedBy: string | null
  reviewedAt: string | null
  reviewRemarks: string | null
  version: number
  createdAt: string
  proposedOperationalReportingPostId: number | null
  proposedOperationalReportingPostTitle: string | null
  proposedAdministrativeReportingPostId: number | null
  proposedAdministrativeReportingPostTitle: string | null
  proposedAcceptingAuthorityPostId: number | null
  proposedAcceptingAuthorityPostTitle: string | null
  proposedSanctionedGroupId: number | null
  proposedSanctionedGroupCode: string | null
  unmappedReasonCode: string | null
  unmappedJustification: string | null
}

// --- POST-07 / Release 3: Hierarchy Diagnostics ---
export type PostHierarchyIssueCode =
  | 'MISSING_OP_REPORTING'
  | 'HOO_HAS_PARENT'
  | 'SELF_REFERENCE_OP'
  | 'SELF_REFERENCE_ADMIN'
  | 'SELF_REFERENCE_ACCEPT'
  | 'CYCLE_DETECTED'
  | 'VACANT_TARGET'
  | 'ABOLISHED_TARGET'
  | 'INACTIVE_TARGET'

export interface PostHierarchyIssue {
  postId: number
  postCode: string
  title: string
  issueCode: PostHierarchyIssueCode
  detail: string
  relatedPostId: number | null
  relatedPostTitle: string | null
}

export interface PostHierarchyDiagnosticsResponse {
  scannedAt: string
  totalActiveScanned: number
  issueCount: number
  issues: PostHierarchyIssue[]
}

export interface PostHierarchyAffectedPost {
  postId: number
  postCode: string
  title: string
}

export interface PostHierarchyPreviewResponse {
  requestId: number
  requestNumber: string
  requestType: PostCreationRequestType
  requestStatus: PostCreationRequestStatus
  subjectPostId: number | null
  subjectPostCode: string | null
  subjectPostTitle: string | null
  currentOpReportingPostId: number | null
  currentOpReportingPostTitle: string | null
  currentAdminReportingPostId: number | null
  currentAdminReportingPostTitle: string | null
  currentAcceptingPostId: number | null
  currentAcceptingPostTitle: string | null
  proposedOpReportingPostId: number | null
  proposedOpReportingPostTitle: string | null
  proposedAdminReportingPostId: number | null
  proposedAdminReportingPostTitle: string | null
  proposedAcceptingPostId: number | null
  proposedAcceptingPostTitle: string | null
  hasActiveIncumbent: boolean
  incumbentEmployeeCode: string | null
  affectedDescendantCount: number
  affectedDescendants: PostHierarchyAffectedPost[]
  routingImpactWarnings: string[]
}

// --- POST-04: Reconciliation / Freeze Workflow ---
export type ReconciliationRequestStatus =
  | 'DRAFT'
  | 'SUBMITTED'
  | 'HOLD_APPROVED'
  | 'HOLD_REJECTED'
  | 'CLEARANCE_SUBMITTED'
  | 'CLEARED'
  | 'WITHDRAWN'

export interface ReconciliationRequestResponse {
  id: number
  requestNumber: string
  targetPostId: number
  targetPostCode: string
  targetBusinessPostCode: string | null
  targetPostTitle: string
  status: ReconciliationRequestStatus
  freezeReason: string
  discrepancySummary: string | null
  sourceDocRefs: string | null
  requestedEffectiveDate: string | null
  clearanceReference: string | null
  clearanceOrderDate: string | null
  approvedCorrectionDetails: string | null
  submittedBy: string | null
  submittedAt: string | null
  holdReviewedBy: string | null
  holdReviewedAt: string | null
  holdReviewRemarks: string | null
  clearanceSubmittedBy: string | null
  clearanceSubmittedAt: string | null
  clearanceReviewedBy: string | null
  clearanceReviewedAt: string | null
  clearanceReviewRemarks: string | null
  version: number
  createdAt: string
  updatedAt: string
}

export interface ReconciliationEvidenceResponse {
  id: number
  requestId: number
  refType: 'SOURCE_DOC' | 'CLEARANCE_ORDER' | 'EVIDENCE'
  refText: string
  refDate: string | null
  notes: string | null
  uploadedBy: string
  uploadedAt: string
}

// --- Document Upload (DocumentUploadController, PIMS_SPEC.md Section 3) ---
export type UploadCategory =
  | 'PHOTO'
  | 'SIGNATURE'
  | 'PAN_CARD'
  | 'AADHAAR'
  | 'CASTE_CERT'
  | 'PWBD_CERT'
  | 'BANK_PROOF'
  | 'QUALIFICATION'
  | 'PAST_SERVICE_NOC'
  | 'APPOINTMENT_ORDER'
  | 'JOINING_REPORT'
  | 'SERVICE_BOOK_SCAN'
  | 'APAR'
  | 'DISCIPLINARY'
  | 'CPF_DISPUTE_ATTACHMENT'
  | 'CPF_WITHDRAWAL_SUPPORTING_DOC'
  | 'PERSONAL_PARTICULARS_CHANGE_REQUEST_ATTACHMENT'
  | 'OTHER'

export interface DocumentUploadResponse {
  fileS3Key: string
  documentCategory: UploadCategory
  originalFileName: string
  mimeType: string
  fileSizeBytes: number
  uploadedAt: string
}

export interface InvalidFilePayloadResponse {
  timestamp: string
  status: number
  errorCode: string
  message: string
  field: string
  allowedMimeTypes: string[]
  maxAllowedSizeBytes: number | null
}

// --- India Post pincode / IFSC lookup proxies (LookupController, FR-EMP.14) ---
export interface PincodeLookupResponse {
  pincode: string
  found: boolean
  district: string | null
  state: string | null
  message: string | null
  postOffices: string[]
}

export interface IfscLookupResponse {
  ifsc: string
  found: boolean
  bankName: string | null
  branch: string | null
  message: string | null
}

// --- Generic Master Data Admin (Section 1 of PIMS_SPEC admin GUIs task) ---
export interface DependencyUsage {
  table: string
  label: string
  activeCount: number
}

export interface DependencyCheckResponse {
  hasActiveDependencies: boolean
  usages: DependencyUsage[]
}

export interface MasterStatusUpdateRequest {
  active: boolean
}

// --- Master Data: Department (DepartmentController) ---
export interface DepartmentResponse {
  id: number
  code: string
  name: string
  description: string | null
  createdAt: string
  updatedAt: string
  deletedAt: string | null
}

export interface DepartmentRequest {
  code: string
  name: string
  description?: string | null
}

// --- Master Data: Designation (DesignationController) ---
export interface DesignationResponse {
  id: number
  title: string
  description: string | null
  createdAt: string
  updatedAt: string
  deletedAt: string | null
  /** V48 (additive) - null until an admin assigns a grade scale via this tab. */
  gradeScaleId: number | null
  scaleCode: string | null
  cadre: Cadre | null
  hierarchyLevel: number | null
  boardLevel: boolean | null
  idaPayScale: string | null
  /** "Director" drives the 60-year/5-year-tenure superannuation rule (V31/V53) instead of the 58-year regular rule - see SuperannuationCalculator's javadoc. */
  categoryType: string | null
}

export interface DesignationRequest {
  title: string
  description?: string | null
  gradeScaleId?: number | null
}

// --- Master Data: Grade Scale Master (GradeScaleController, /api/v1/masters/grade-scales) ---
// New, additive Board/Executive/Staff 15-grade hierarchy alongside (not instead of) PayScale below -
// see GradeScaleMaster.java's javadoc for why pay_scale_master/PayScaleController were left untouched.
export type Cadre = 'BOARD' | 'EXECUTIVE' | 'STAFF'

export interface GradeScaleMasterResponse {
  id: number
  scaleCode: string
  cadre: Cadre
  hierarchyLevel: number
  boardLevel: boolean
  minimumBasic: number
  maximumBasic: number
  idaScaleLabel: string
  incrementRate: number
  scaleType: ScaleType
  /** Already formatted as "dd-MM-yyyy" by the backend (@JsonFormat) - render as-is, do NOT pass through formatDate() (which expects ISO yyyy-MM-dd and would mis-parse this). */
  effectiveDate: string
  contractualLumpsum: number | null
  outsourcedCtc: number | null
  active: boolean
}

/** POST /api/v1/masters/grade-scales - effectiveDate is plain ISO (yyyy-MM-dd) on this write side (unlike GradeScaleMasterResponse's pre-formatted read side) - send it through DatePicker's ISO output, never the response's dd-MM-yyyy string. */
export interface GradeScaleCreateRequest {
  scaleCode: string
  cadre: Cadre
  hierarchyLevel: number
  boardLevel: boolean
  minimumBasic: number
  maximumBasic: number
  incrementRate?: number | null
  effectiveDate: string
  contractualLumpsum?: number | null
  outsourcedCtc?: number | null
  active: boolean
}

/** PUT /api/v1/masters/grade-scales/{scaleCode} - same shape as GradeScaleCreateRequest minus scaleCode itself (path-supplied, immutable). */
export type GradeScaleUpdateRequest = Omit<GradeScaleCreateRequest, 'scaleCode'>

// --- Compensation ledgers (V50: regular_pay_fixations / contractual_engagements / outsourced_deployments) ---
// Renewal dates are strictly dd-MM-yyyy on the wire (both request and response) for this feature only
// - unlike GradeScaleCreateRequest above, convert DatePicker's ISO output via formatDate() before
// sending, never send the raw ISO value here.

/** POST /api/v1/employees/{id}/renew-contract */
export interface RenewContractRequest {
  monthlyLumpsum: number
  contractStartDate: string
  contractEndDate: string
  approvalRefNo: string
  scaleCode?: string | null
  engagementTerms?: string | null
}

export interface ContractualEngagementResponse {
  id: number
  employeeId: number
  scaleCode: string | null
  monthlyLumpsum: number
  contractStartDate: string
  contractEndDate: string
  approvalRefNo: string
  engagementTerms: string | null
  current: boolean
}

/** POST /api/v1/employees/{id}/renew-deployment */
export interface RenewDeploymentRequest {
  vendorId?: number | null
  monthlyCtc: number
  agencyBillingRate?: number | null
  deploymentStartDate: string
  deploymentEndDate: string
  workOrderRef: string
  scaleCode?: string | null
}

export interface OutsourcedDeploymentResponse {
  id: number
  employeeId: number
  vendorId: number | null
  vendorName: string | null
  scaleCode: string | null
  monthlyCtc: number
  agencyBillingRate: number | null
  deploymentStartDate: string
  deploymentEndDate: string
  workOrderRef: string
  current: boolean
}

// --- Master Data: Pay Scale (PayScaleController) ---
// ScaleType ('IDA' | 'CDA') is declared once below, alongside DaRateHistory - reused here as-is.
export interface PayScaleResponse {
  id: number
  scaleType: ScaleType
  grade: string
  minimumBasic: number
  maximumBasic: number
  incrementRate: number
  active: boolean
  createdAt: string
  updatedAt: string
}

export interface PayScaleRequest {
  scaleType: ScaleType
  grade: string
  minimumBasic: number
  maximumBasic: number
  incrementRate: number
  active: boolean
}

// --- Master Data: Manpower Vendors (VendorMasterController) ---
export interface VendorMasterResponse {
  id: number
  vendorCode: string
  vendorName: string
  tradeName: string | null
  gstin: string | null
  panNumber: string | null
  epfRegistrationNo: string | null
  esicRegistrationNo: string | null
  contractStartDate: string
  contractEndDate: string
  contactPerson: string | null
  contactPhone: string | null
  contactEmail: string | null
  officeAddress: string | null
  serviceChargePercentage: number | null
  active: boolean
}

/** vendorCode is deliberately absent - it is system-generated on create and never accepted from the client (see VendorMasterRequest.java). */
export interface VendorMasterRequest {
  vendorName: string
  tradeName?: string | null
  gstin?: string | null
  panNumber?: string | null
  epfRegistrationNo?: string | null
  esicRegistrationNo?: string | null
  contractStartDate: string
  contractEndDate: string
  contactPerson?: string | null
  contactPhone?: string | null
  contactEmail?: string | null
  officeAddress?: string | null
  serviceChargePercentage?: number | null
  active: boolean
}

// --- Master Data: State / District (StateMasterController / DistrictMasterController) ---
export type StateType = 'STATE' | 'UNION_TERRITORY' | 'NATIONAL_CAPITAL_TERRITORY'

export interface StateMasterResponse {
  id: string
  stateCode: string
  stateName: string
  stateType: StateType
  active: boolean
  isRemoteArea: boolean
  /** "0.00" when isRemoteArea is false; (0.00, 100.00] when true - see V67's chk_state_remote_allowance_rule. */
  remoteAllowancePercentage: number
  createdAt: string
  updatedAt: string
}

export interface StateMasterRequest {
  stateCode: string
  stateName: string
  stateType: StateType
  active: boolean
  isRemoteArea: boolean
  remoteAllowancePercentage: number
}

export interface DistrictMasterResponse {
  id: string
  districtCode: string
  districtName: string
  stateId: string
  stateName: string
  active: boolean
  createdAt: string
}

export interface DistrictMasterRequest {
  districtCode: string
  districtName: string
  stateId: string
  active: boolean
}

// --- Master Data: Regional Office (RegionalOfficeController) ---
export type OfficeType = 'HEAD_OFFICE' | 'REGIONAL_OFFICE' | 'WAREHOUSE'
export type CityClass = 'X' | 'Y' | 'Z'

export interface RegionalOfficeResponse {
  id: number
  code: string
  name: string
  state: string
  cityClass: CityClass
  active: boolean
  officeType: OfficeType
  addressLine: string | null
  city: string | null
  district: string | null
  districtCode: string | null
  pinCode: string | null
  latitude: number | null
  longitude: number | null
  geofenceRadiusMeters: number
  recreationClubDeduction: number
  procurementAllowanceApplicable: boolean
  createdAt: string
  updatedAt: string
}

export interface RegionalOfficeRequest {
  code: string
  name: string
  state: string
  cityClass: CityClass
  active: boolean
  officeType: OfficeType
  addressLine?: string | null
  city?: string | null
  district?: string | null
  districtCode?: string | null
  pinCode?: string | null
  latitude?: number | null
  longitude?: number | null
  geofenceRadiusMeters?: number | null
  recreationClubDeduction?: number | null
  procurementAllowanceApplicable: boolean
}

// --- Master Data: DPC (DpcController) ---
export type DpcType = 'DPC' | 'SUB_DPC'

export interface DpcResponse {
  id: number
  roId: number
  roCode: string
  roName: string
  code: string
  name: string
  district: string
  state: string
  latitude: number | null
  longitude: number | null
  geofenceRadiusMeters: number | null
  active: boolean
  shortName: string | null
  dpcType: DpcType
  districtCode: string | null
  cityClass: CityClass
  createdAt: string
  updatedAt: string
}

export interface DpcRequest {
  roId: number
  code: string
  name: string
  district: string
  state?: string | null
  latitude?: number | null
  longitude?: number | null
  geofenceRadiusMeters?: number | null
  active: boolean
  shortName?: string | null
  dpcType: DpcType
  districtCode?: string | null
  cityClass: CityClass
}

// --- e-Service Book (ServiceBookEventResponse) ---
export interface ServiceBookEventResponse {
  id: number
  eventDate: string
  eventType: string
  orderNumber: string | null
  orderDate: string | null
  departmentName: string | null
  designationTitle: string | null
  regionalOfficeName: string | null
  basicPay: number | null
  /** EL encashment structured metadata (V64) - null for every non-encashment event type. */
  daysEncashed: number | null
  daRate: number | null
  grossAmount: number | null
  eventDescription: string | null
  remarks: string | null
  isMigrated: boolean
  /** Leave/financial source trace (V109) - null on every non-Leave event. */
  leaveSourceType?: string | null
  leaveSourceId?: number | null
  leaveLedgerEntryId?: number | null
  leaveFinancialEventId?: number | null
  leaveRevisionId?: number | null
}

/** Closed vocabulary for POST /api/v1/employees/:id/service-book - the read side (above) stays free-text for legacy-migrated entries. */
export type CareerEventType =
  | 'PROMOTION'
  | 'TRANSFER'
  | 'MACP'
  | 'PAY_REVISION'
  | 'PENALTY_WITHHOLD_INCREMENT'
  | 'PENALTY_CENSUROUS'
  | 'EOL_LWP'
  | 'EARNED_LEAVE_ENCASHABLE'
  | 'TRANSFER_RELEASE'
  | 'TRANSFER_JOINING'
  | 'TRANSFER_BENEFIT_EL_CREDIT'
  | 'PAY_FIXATION'

export interface ServiceBookEventRequest {
  eventDate: string
  eventType: CareerEventType
  orderNumber?: string | null
  orderDate?: string | null
  departmentId?: number | null
  designationId?: number | null
  regionalOfficeId?: number | null
  gradeScaleId?: number | null
  basicPay?: number | null
  remarks?: string | null
}

// --- Director Ministry Extension & Superannuation Calculator ---
export interface MinistryExtensionRequest {
  orderNumber: string
  orderDate: string
  extendedUptoDate?: string | null
  remarks?: string | null
}

export interface SuperannuationExtensionResponse {
  employeeId: number
  isMinistryExtended: boolean
  ministryExtensionOrderNo: string | null
  ministryExtensionOrderDate: string | null
  ministryExtendedUpto: string | null
  superannuationDate: string
  calculationBasis: string | null
}

export interface SuperannuationCalculationPreviewResponse {
  employeeId: number
  dateOfBirth: string
  regularSuperannuationDate58: string
  directorSuperannuationDate60: string
  director5YearTermDate: string | null
  actualSuperannuationDate: string | null
  actualCalculationBasis: string | null
  isBoardDirector: boolean
  isMinistryExtended: boolean
  ministryExtendedUpto: string | null
}

// --- Leave ---
/** FIRST_HALF/SECOND_HALF is CL-only (LeaveValidationService enforces that) - null/omitted on a request means FULL_DAY. */
export type LeaveSession = 'FULL_DAY' | 'FIRST_HALF' | 'SECOND_HALF'

/** Tracked separately from `status` - a PENDING_APPROVAL application can pass through zero or more RECOMMENDED forwards before reaching SANCTIONED/REJECTED. */
export type LeaveWorkflowStage = 'DRAFT' | 'PENDING_VERIFICATION' | 'BALANCE_HELD' | 'SUBMITTED' | 'RECOMMENDED' | 'SANCTIONED' | 'REJECTED' | 'CANCELLED'

export type LeaveActionType = 'SUBMIT' | 'RECOMMEND_FORWARD' | 'SANCTION' | 'REJECT' | 'CANCEL'

export interface LeaveApplicationResponse {
  id: number
  employeeId: number
  employeeCode: string
  leaveTypeId: number
  leaveTypeCode: string
  startDate: string
  endDate: string
  totalDays: number
  reason: string
  status: string
  leaveSession: LeaveSession
  approverPostId: number | null
  approverEmployeeId: number | null
  workflowStage: LeaveWorkflowStage
  /** Whose desk the file is on right now - starts as approverEmployeeId at submit(), moves with every forward(). */
  currentAssignedToEmployeeId: number | null
  currentAssignedToName: string | null
  currentAssignedToDesignation: string | null
  /** Links a combined CL+RH pair (CombinedLeaveApplicationService) - null for a standalone application. */
  groupApplicationId: string | null
  rhEntryId: number | null
  debitedEnjoyableDays: number | null
  debitedEncashableDays: number | null
  outstationIntent: boolean
  outstationDepartureAt: string | null
  outstationReturnAt: string | null
  outstationAddress: string | null
  outstationContact: string | null
  createdAt: string
  updatedAt: string
  /** Commuted Leave evidence (accepted P2 backend); absent for ordinary leave. */
  commutedCategory?: string | null
  medicalDocumentId?: number | null
  medicalVerificationStatus?: 'PENDING' | 'VERIFIED' | 'REJECTED' | null
  fitnessDocumentId?: number | null
  fitnessVerificationStatus?: 'PENDING' | 'VERIFIED' | 'REJECTED' | null
  actualResumptionDate?: string | null
  /** JCI leave policy (V118): accounting (BALANCE / NON_DEBIT / ADVANCE_HPL) and the pay consequence Payroll must apply. */
  accountingMode?: string | null
  payConsequence?: string | null
  payrollIntegrationPending?: boolean
  policyClause?: string | null
  categoryDetails?: Record<string, unknown> | null
  abroadVisit?: boolean
  personnelCleared?: boolean
  personnelClearanceRequired?: boolean
}

export interface LeaveApplicationRequest {
  employeeId: number
  leaveTypeId: number
  startDate: string
  endDate: string
  totalDays: number
  reason: string
  leaveSession?: LeaveSession | null
  outstationIntent?: boolean
  outstationDepartureAt?: string | null
  outstationReturnAt?: string | null
  outstationAddress?: string | null
  outstationContact?: string | null
  /** Mandatory for Commuted Leave; defaults to Medical in the application form. */
  commutedCategory?: 'MEDICAL' | 'STUDY_PUBLIC_INTEREST' | 'MATERNITY_ADOPTION_CONTINUATION' | null
  /** Category-specific details required by the leave policy (delivery date, ground, purpose ...). */
  categoryDetails?: Record<string, unknown> | null
}

export type StationLeaveStatus = 'DRAFT' | 'PENDING_VERIFICATION' | 'BALANCE_HELD' | 'SANCTIONED' | 'RETURN_CONFIRMED' | 'REJECTED' | 'CANCELLED'

export interface StationLeaveRequest {
  departureAt: string
  returnAt: string
  outstationAddress: string
  contactDetails: string
  purpose: string
}

export interface StationLeaveResponse extends StationLeaveRequest {
  id: number
  linkedLeaveApplicationId: number | null
  status: StationLeaveStatus
  deemedGranted: boolean
  decidedByEmployeeId: number | null
  decisionRemarks: string | null
  reportingAuthorityId: number | null
  reportingAuthorityName: string | null
  currentAssignedToId: number | null
  currentAssignedToName: string | null
  returnConfirmedAt: string | null
  returnConfirmedByEmployeeId: number | null
  returnConfirmationRemarks: string | null
  createdAt: string
  updatedAt: string
}

export interface LeaveRecordCardEntryResponse {
  date: string
  deltaDays: number
  transactionType: 'APPROVED_LEAVE' | 'LATE_ATTENDANCE_DEDUCTION' | 'REVERSAL'
  reason: string
  sanctioningAuthority: string
  closingBalance: number
  leaveApplicationId: number | null
  ledgerEntryId: number | null
}

export interface LeaveRecordCardResponse {
  year: number
  leaveTypeId: number
  leaveTypeCode: 'CL' | 'RH'
  leaveTypeName: string
  openingBalance: number
  closingBalance: number
  entries: LeaveRecordCardEntryResponse[]
}

export interface StandaloneRhApplicationRequest {
  rhHolidayId: number
  reason: string
  outstationIntent?: boolean
  outstationDepartureAt?: string | null
  outstationReturnAt?: string | null
  outstationAddress?: string | null
  outstationContact?: string | null
}

export interface RhEligibilityResponse {
  holidayId: number
  holidayDate: string
  holidayName: string
  eligible: boolean
  reason: string | null
  retrospectiveDeadline: string | null
}

// --- Leave routing / forwarding / sanctioning (LeaveRoutingController, /api/v1/leaves) ---
export interface LeaveForwardRequest {
  forwardedToEmployeeId: number
  remarks?: string | null
}

/** Shared by sanction (remarks optional) and reject (remarks mandatory - the backend enforces that). */
export interface LeaveDecisionRequest {
  remarks?: string | null
}

export interface LeaveRoutingActionResponse {
  id: number
  actionType: LeaveActionType
  actionByEmployeeId: number
  actionByName: string
  actionByDesignation: string | null
  forwardedToEmployeeId: number | null
  forwardedToName: string | null
  remarks: string | null
  createdAt: string
}

export interface LeaveSanctionHistoryResponse {
  id: number
  employeeCode: string
  employeeName: string
  leaveTypeCode: string
  startDate: string
  endDate: string
  totalDays: number
  forwardedByName: string | null
  sanctionedByName: string | null
  decidedAt: string
  status: string
}

// --- Leave types (LeaveTypeController, Phase A) ---
export interface LeaveTypeResponse {
  id: number
  code: string
  name: string
  annualQuota: number
  maxAccumulationDays: number | null
  isEncashable: boolean
  careerLimitDays: number | null
  active: boolean
  createdAt: string
  updatedAt: string
}

// --- Leave Type Master & Cadre Eligibility (LeaveTypeMasterController, /api/v1/master/leave-types) ---
export interface LeaveTypeMasterResponse {
  id: number
  code: string
  name: string
  maxAccumulationCap: number | null
  isEncashable: boolean
  isAccumulative: boolean
  active: boolean
  eligibleCategories: EmploymentCategory[]
}

export interface LeaveTypeMasterUpdateRequest {
  maxAccumulationCap: number | null
  isEncashable: boolean
  eligibleCategories: EmploymentCategory[]
}

// --- Device Registration (RegisteredDeviceController, /api/v1/attendance/devices) ---
export type DeviceType = 'ANDROID_MOBILE' | 'IOS_MOBILE' | 'LAPTOP_DESKTOP_WEB' | 'LAPTOP_DESKTOP_CLIENT' | 'BIOMETRIC_TERMINAL'
export type DeviceApprovalStatus = 'PENDING_REVIEW' | 'APPROVED' | 'REJECTED' | 'SUSPENDED' | 'REVOKED'

export interface RegisteredDeviceResponse {
  id: number
  employeeId: number
  employeeCode: string
  employeeName: string
  officeName: string
  deviceName: string
  deviceType: DeviceType
  deviceIdentifier: string
  platform: string | null
  status: DeviceApprovalStatus
  isMobile: boolean
  replacesDeviceId: number | null
  rejectedReason: string | null
  suspendedReason: string | null
  reviewedByName: string | null
  reviewedAt: string | null
  approvedByName: string | null
  approvedAt: string | null
  credentialIssued: boolean
  attestationProvider: string | null
  lastAttestationResult: string | null
  createdAt: string
}

export interface DeviceRegistrationRequest {
  deviceName: string
  deviceType: DeviceType
  deviceIdentifier: string
  platform: string | null
  replacesDeviceId?: number | null
  publicKeyBase64?: string | null
  keyAlgorithm?: string | null
}

export interface DeviceStatusUpdateRequest {
  status: DeviceApprovalStatus
  reason?: string | null
}

// --- Biometric Registration (AttendanceIdentityController + BiometricReviewController) ---
export type BiometricReviewStatus = 'PENDING_REVIEW' | 'APPROVED' | 'REJECTED' | 'SUSPENDED' | 'RE_REGISTRATION_REQUIRED'
export type BiometricEnrollmentMode = 'STANDARD' | 'REMOTE'

export interface FaceStatusResponse {
  enrolled: boolean
  templateVersion: number | null
  reviewStatus: BiometricReviewStatus | null
  enrollmentMode: BiometricEnrollmentMode | null
  rejectedReason: string | null
  suspendedReason: string | null
}

export interface BiometricQueueRow {
  employeeId: number
  employeeCode: string
  employeeName: string
  templateVersion: number
  reviewStatus: BiometricReviewStatus
  enrollmentMode: BiometricEnrollmentMode
  assignedReviewerId: number | null
  enrolledAt: string
}

export interface BiometricStatusResponse {
  enrolled: boolean
  employeeCode: string
  employeeName: string
  templateVersion: number
  reviewStatus: BiometricReviewStatus
  enrollmentMode: BiometricEnrollmentMode
  rejectedReason: string | null
  suspendedReason: string | null
  reviewedByEmployeeId: number | null
  reviewedAt: string | null
  assignedReviewerId: number | null
  enrolledAt: string
}

export interface BiometricReviewDecisionRequest {
  status: BiometricReviewStatus
  reason?: string | null
}

// --- Leave balances (LeaveBalanceController, Phase E) ---
export interface LeaveBalanceResponse {
  id: number
  leaveTypeId: number
  leaveTypeCode: string
  leaveTypeName: string
  year: number
  creditedDays: number
  usedDays: number
  reservedDays: number
  availableDays: number
  updatedAt: string
  /** LEGACY / RECONCILIATION_REQUIRED / VERIFIED / UNIFIED_ACTIVE - UNIFIED_ACTIVE EL/HPL is one statutory pool. */
  authorityState?: 'LEGACY' | 'RECONCILIATION_REQUIRED' | 'VERIFIED' | 'UNIFIED_ACTIVE'
  bufferDays?: number
  reservedBufferDays?: number
  unifiedAvailableDays?: number
}

// --- Leave application preview (LeaveApplicationController /preview, Phase D) ---
export interface LeaveApplicationPreviewRequest {
  employeeId: number
  leaveTypeId: number
  startDate: string
  endDate: string
  leaveSession?: LeaveSession | null
  categoryDetails?: Record<string, unknown> | null
}

export interface LeaveApplicationPreviewResponse {
  calendarDays: number
  /** null when valid is false - no meaningful figure exists for a rejected date range. */
  debitableDays: number | null
  valid: boolean
  /** The CCS-rule violation text when valid is false, null otherwise. */
  message: string | null
  /** Stable business reason code of the rule that rejected the application. */
  reasonCode?: string | null
  accountingMode?: string | null
  payConsequence?: string | null
  payrollIntegrationPending?: boolean
  warnings?: string[]
  /** The figures the rule used (superannuation date, completed months, ceiling ...). */
  facts?: Record<string, unknown>
}

// --- JCI leave policy (LeavePolicyService / LeavePolicyWorkflowService) ---

export interface LeavePolicyField {
  key: string
  label: string
  type: 'text' | 'date' | 'boolean' | 'select' | 'child'
  required: boolean
  options: string[]
}

/** One leave category as the backend evaluates it for the signed-in employee (eligibility is authoritative on the server). */
export interface LeavePolicyCategory {
  leaveTypeId: number
  code: string
  name: string
  applicable: boolean
  reasonCode: string | null
  message: string | null
  accountingMode: string
  payConsequence: string | null
  payrollIntegrationPending: boolean
  entitlement: string | null
  limits: string | null
  usage: string | null
  sourceClause: string | null
  policyNote: string | null
  authorityConfirmed: boolean
  fields: LeavePolicyField[]
  documents: string[]
}

export interface LeaveEvidenceRequirement {
  evidenceType: string
  description: string
  requiredAt: 'SUBMISSION' | 'SANCTION' | 'RESUMPTION'
  satisfied: boolean
}

export interface LeaveEvidenceItem {
  id: number
  applicationId: number
  evidenceType: string
  documentId: number
  submittedBy: number
  verificationStatus: 'PENDING' | 'VERIFIED' | 'REJECTED'
  verifiedBy: number | null
  remarks: string | null
}

/** Leave Conversion request (Policy 14) as the backend returns it. */
export interface LeaveConversionView {
  id: number
  originalApplicationId: number
  originalLeaveType: string
  targetLeaveTypeCode: string
  targetLeaveTypeName: string
  status: 'PENDING' | 'APPROVED' | 'REJECTED' | 'CANCELLED'
  reason: string
  startDate: string
  endDate: string
  returnDate: string
  deadline: string
  requestedAt: string
  employeeCode: string
  employeeName: string
  assignedToName: string
  decidedAt: string | null
  decisionRemarks: string | null
  newApplicationId: number | null
  payrollAdjustmentPending: boolean
}

export interface LeaveEvidenceView {
  requirements: LeaveEvidenceRequirement[]
  attached: LeaveEvidenceItem[]
}

// --- Leave ledger (LeaveLedgerEntryController, Phase C) ---
export interface LeaveLedgerEntryResponse {
  id: number
  employeeId: number
  employeeCode: string
  leaveTypeId: number
  leaveTypeCode: string
  entryDate: string
  deltaDays: number
  description: string
  source: LeaveLedgerSource
  relatedDailyAttendanceId: number | null
  relatedLeaveApplicationId: number | null
  createdAt: string
}

export type LeaveLedgerSource =
  | 'AUTO_LATE_DEDUCTION'
  | 'COMMUTED_LEAVE_HPL_DEBIT'
  | 'BASELINE_TAKEON'
  | 'EL_SEMI_ANNUAL_ACCRUAL'
  | 'EL_EOL_LAPSE_DEDUCTION'
  | 'EL_ENCASHMENT_DEBIT'
  | 'ATTENDANCE_PENALTY_REFUND'
  | 'TRANSFER_JT_CONVERSION'
  | 'TERMINAL_ENCASHMENT'
  | 'MIGRATION_OPENING_BALANCE'
  | 'EL_AVAILMENT_DEBIT'
  | 'HPL_AVAILMENT_DEBIT'
  | 'EL_AVAILMENT_REVERSAL'
  | 'HPL_AVAILMENT_REVERSAL'
  | 'COMMUTED_LEAVE_HPL_REVERSAL'
  | 'HPL_SEMI_ANNUAL_ACCRUAL'
  | 'EL_BUFFER_RECONCILIATION'
  | 'EL_BUFFER_LAPSE'
  | 'COMMUTED_LEAVE_CLAWBACK_RECLASSIFICATION'
  | 'EL_ENCASHMENT_REVERSAL'
  | 'TERMINAL_EL_ENCASHMENT'
  | 'TERMINAL_HPL_ENCASHMENT'
  | 'TERMINAL_EL_ENCASH_REVERSAL'
  | 'TERMINAL_HPL_ENCASH_REVERSAL'

// --- ALMS Phase 2/3: EL entitlement sub-ledger (LeaveEntitlementBalanceController) ---
export interface LeaveEntitlementBalanceResponse {
  id: number
  employeeId: number
  leaveTypeId: number
  leaveTypeCode: string
  year: number
  openingBalance: number
  creditedDays: number
  availedDays: number
  reservedDays: number
  encashedDays: number
  lapsedDays: number
  currentBalance: number
  availableBalance: number
  encashableOpening: number
  encashableCredited: number
  encashableAvailed: number
  encashableReserved: number
  encashableEncashed: number
  encashableCurrent: number
  encashableAvailable: number
  enjoyableOpening: number
  enjoyableCredited: number
  enjoyableAvailed: number
  enjoyableReserved: number
  enjoyableCurrent: number
  enjoyableAvailable: number
  separateAccountOpening: number
  separateAccountCurrent: number
  separateAccountAvailable: number
}

// --- ALMS Phase 2/3: baseline take-on (LeaveBaselineTakeOnController) ---
export interface BaselineTakeOnRequest {
  employeeId: number
  leaveTypeId: number
  asOnDate: string
  openingBalance: number
  physicalServiceBookFolio?: string | null
  verificationOrderRef?: string | null
}

export interface BaselineTakeOnResponse {
  baselineId: string
  employeeId: number
  employeeCode: string
  leaveTypeId: number
  leaveTypeCode: string
  asOnDate: string
  openingBalance: number
  physicalServiceBookFolio: string | null
  verificationOrderRef: string | null
  verifiedByEmployeeId: number | null
  locked: boolean
  createdAt: string
  status: 'PENDING_APPROVAL' | 'APPROVED'
  enteredByUsername: string | null
  enteredAt: string | null
  approvedByUsername: string | null
  approvedAt: string | null
}

// --- ALMS Phase 2/3: combined CL+RH (CombinedLeaveController) ---
export interface CombinedLeaveApplicationRequest {
  clLeaveTypeId: number
  clStartDate: string
  clEndDate: string
  clSession?: LeaveSession | null
  rhLeaveTypeId: number
  rhDate: string
  rhSession?: LeaveSession | null
  rhHolidayId: number
  reason: string
  outstationIntent?: boolean
  outstationDepartureAt?: string | null
  outstationReturnAt?: string | null
  outstationAddress?: string | null
  outstationContact?: string | null
}

export interface CombinedLeaveApplicationResponse {
  groupApplicationId: string
  clApplication: LeaveApplicationResponse
  rhApplication: LeaveApplicationResponse
}

// --- ALMS Phase 2/3: EL encashment (LeaveEncashmentController) ---
export type EncashmentType = 'IN_SERVICE_EL' | 'SUPERANNUATION' | 'SEPARATION'
export type ApprovalStatus = 'PENDING' | 'APPROVED' | 'REJECTED'

export interface LeaveEncashmentRequest {
  employeeId: number
  encashmentType: EncashmentType
  elDaysClaimed: number
  hplDaysClaimed?: number | null
}

export interface EncashmentGateDecisionRequest {
  approve: boolean
  remarks?: string | null
  sanctionedGrossAmount?: number
  tdsAmount?: number
  paymentRoute?: 'PAYROLL' | 'SUPPLEMENTARY_BILL'
  payrollYear?: number
  payrollMonth?: number
}

export interface LeaveEncashmentResponse {
  id: number
  employeeId: number
  employeeCode: string
  fullName: string
  designation: string | null
  /** Null when the caller isn't the admin-review listing (the only endpoint that resolves it - see LeaveEncashmentService.listForAdminReview). */
  currentBasicPay: number | null
  encashmentType: EncashmentType
  elDaysClaimed: number
  hplDaysClaimed: number
  hrApprovalStatus: ApprovalStatus
  hrApprovedByEmployeeId: number | null
  hrApprovedAt: string | null
  hrRemarks: string | null
  financeApprovalStatus: ApprovalStatus
  financeApprovedByEmployeeId: number | null
  financeApprovedAt: string | null
  financeRemarks: string | null
  financeSanctionedGrossAmount?: number | null
  financeTdsAmount?: number | null
  financeNetAmount?: number | null
  financePaymentRoute?: 'PAYROLL' | 'SUPPLEMENTARY_BILL' | null
  scheduledPayrollYear?: number | null
  scheduledPayrollMonth?: number | null
  payrollEligible: boolean
  serviceBookEntryId: number | null
  /** Null for applications submitted before V63 and never finance-approved since. */
  daRateApplied: number | null
  daEffectiveDate: string | null
  grossAmount: number | null
  arrearSettled: boolean
  arrearAmount: number
  arrearDaRateDiff: number
  /** Non-null once queued into a payroll run (PayrollRunService.compute()); null means not yet queued for any run. */
  payrollCycleYear: number | null
  payrollCycleMonth: number | null
  payrollProcessed: boolean
  /** The arrear's own (possibly later) payroll queue - independent of payrollCycleYear/Month above. */
  arrearPayrollCycleYear: number | null
  arrearPayrollCycleMonth: number | null
  applicationDate: string
  createdAt: string
  updatedAt: string
  /** Non-null only if the applicant withdrew this application while it was still PENDING at both gates - see LeaveEncashmentService.withdraw(). */
  withdrawnAt: string | null
  withdrawalReason: string | null
}

export interface WithdrawEncashmentRequest {
  reason?: string | null
}

/** Month/year-wise sanction history row - voucherRefNo is a synthesized "ELE-{id}" display value, not a real finance voucher number (this schema has no separate voucher-numbering system). */
export interface LeaveEncashmentHistoryResponse {
  id: number
  voucherRefNo: string
  employeeId: number
  employeeCode: string
  fullName: string
  designation: string | null
  elDaysClaimed: number
  basicPay: number | null
  daRateApplied: number | null
  grossAmount: number | null
  sanctionedGrossAmount: number | null
  tdsAmount: number
  netAmount: number | null
  paymentRoute: 'PAYROLL' | 'SUPPLEMENTARY_BILL' | null
  scheduledPayrollYear: number | null
  scheduledPayrollMonth: number | null
  arrearAmount: number
  arrearSettled: boolean
  hrApprovedAt: string | null
  hrApprovedByName: string | null
  hrApprovedByDesignation: string | null
  financeApprovedAt: string | null
  financeApprovedByEmployeeId: number | null
  financeApprovedByName: string | null
  financeApprovedByDesignation: string | null
  financeRecalledAt: string | null
  financeRecallReason: string | null
  status: 'SANCTIONED' | 'REJECTED'
}

// --- ALMS Phase 2/3: attendance regularization (AttendanceRegularizationController) ---
/**
 * The real backend enum (AttendanceRegularizationApplicationRepository /
 * V36's ck_attendance_regularization_reason_code CHECK constraint) - not the
 * MISSED_IN_PUNCH/MISSED_OUT_PUNCH/LOCAL_OFFICIAL_DUTY/TECHNICAL_FAILURE/
 * PERSONAL_EMERGENCY set the Phase 3 spec names, which don't exist on the
 * backend and would fail every submission with a constraint violation.
 */
export type RegularizationReasonCode = 'FORGOT_PUNCH' | 'DEVICE_FAILURE' | 'FIELD_DUTY' | 'GEOFENCE_ISSUE' | 'SYSTEM_ERROR' | 'OTHER'

export interface AttendanceRegularizationRequest {
  employeeId: number
  attendanceDate: string
  reasonCode: RegularizationReasonCode
  remarks?: string | null
  correctedInTime: string
  correctedOutTime: string
}

export interface RegularizationDecisionRequest {
  approve: boolean
  remarks?: string | null
}

export interface AttendanceRegularizationResponse {
  id: number
  employeeId: number
  employeeCode: string
  employeeName: string
  attendanceDate: string
  dailyAttendanceId: number | null
  reasonCode: RegularizationReasonCode
  remarks: string | null
  correctedInTime: string
  correctedOutTime: string
  /** The day's real punch times (DailyAttendance.inTime/outTime) - null when there is no linked daily_attendance row (e.g. a genuinely missed punch being regularized) or no punch was recorded on that side. */
  actualInTime: string | null
  actualOutTime: string | null
  approvalStatus: ApprovalStatus
  designatedApproverId: number | null
  approvedAt: string | null
  approverRemarks: string | null
  createdAt: string
}

// --- Loans ---
export interface EmployeeLoanResponse {
  id: number
  loanTypeId: number
  loanTypeName: string
  employeeId: number
  employeeCode: string
  loanAccountNumber: string
  principalAmount: number
  interestRate: number
  totalInstallments: number
  remainingInstallments: number
  outstandingPrincipal: number
  status: string
  sanctionDate: string
  createdAt: string
  updatedAt: string
}

// --- APAR ---
export interface EmployeeAparResponse {
  id: number
  aparCycleId: number
  aparCycleYear: string
  employeeId: number
  employeeCode: string
  reportingOfficerId: number
  reviewingOfficerId: number
  acceptingAuthorityId: number
  status: string
  selfAppraisalText: string | null
  reportingScore: number | null
  reportingRemarks: string | null
  reviewingScore: number | null
  reviewingRemarks: string | null
  finalScore: number | null
  finalGrading: string | null
  representationText: string | null
  createdAt: string
  updatedAt: string
}

/** POST /api/apar - EmployeeApar's frozen-snapshot model: reporting/reviewing/accepting are fixed at initiation. */
export interface EmployeeAparRequest {
  aparCycleId: number
  employeeId: number
  reportingOfficerId: number
  reviewingOfficerId: number
  acceptingAuthorityId: number
  /** Optional: free-text summary of which fields above were accepted from GET /initiation-defaults vs overridden by HR - recorded to the audit trail only, never alters the frozen columns. */
  derivationNote?: string | null
}

/** GET /api/apar/initiation-defaults?employeeId=&asOf= - non-mutating; a suggestion only, HR always confirms/overrides via POST /api/apar. */
export interface AparOfficerSuggestion {
  employeeId: number | null
  employeeCode: string | null
  employeeName: string | null
  membershipCode: string | null
  reasonCode: string
  message: string
}
export interface AparInitiationDefaults {
  employeeId: number
  reportingOfficer: AparOfficerSuggestion
  reviewingOfficer: AparOfficerSuggestion
  acceptingAuthority: AparOfficerSuggestion
}

export interface AparCycleResponse {
  id: number
  cycleYear: string
  startDate: string
  endDate: string
  status: string
  createdAt: string
  updatedAt: string
}

// --- DA Rate History (DaRateHistoryController) ---
export type ScaleType = 'IDA' | 'CDA'

/** effectiveTo is server-computed (never client-supplied) - null means still current. */
export interface DaRateHistoryResponse {
  id: number
  scaleType: ScaleType
  effectiveFrom: string
  effectiveTo: string | null
  daPercentage: number
  active: boolean
  orderNumber: string | null
  orderDate: string | null
  remarks: string | null
}

export interface DaRateHistoryRequest {
  scaleType: ScaleType
  effectiveFrom: string
  daPercentage: number
  active: boolean
  orderNumber?: string | null
  orderDate?: string | null
  remarks?: string | null
}

// --- CPSE IDA Enhancement / Arrear Projection (IdaProjectionController) ---
export type DaProjectionBatchStatus = 'DRAFT' | 'ORDER_COMMITTED'

export interface IdaProjectionSimulateRequest {
  scaleType: ScaleType
  newDaRate: number
  effectiveFrom: string
  drawalMonth: number
  drawalYear: number
}

/** One calendar month's org-wide totals across every impacted employee. */
export interface IdaProjectionMonthWiseSummary {
  salMonth: number
  salYear: number
  monthLabel: string
  totalDeltaDa: number
  totalEmployeeCpfArrear: number
  totalEmployerJcpfArrear: number
  totalEmployeeNpsArrear: number
  totalEmployerNpsArrear: number
  totalNetMonthlyArrear: number
  totalEmployerCostMonthly: number
}

export interface IdaProjectionSummaryResponse {
  id: number
  projectionCode: string
  scaleType: ScaleType
  oldDaRate: number
  newDaRate: number
  effectiveFrom: string
  expectedDrawalMonth: number
  expectedDrawalYear: number
  retroMonthsCount: number
  totalActiveEmployees: number
  totalMonthlyGrossDelta: number
  totalMonthlyEmployerCostDelta: number
  totalArrearGrossOutgo: number
  totalArrearNetOutgo: number
  totalEmployerCostOutgo: number
  status: DaProjectionBatchStatus
  monthWiseBreakup: IdaProjectionMonthWiseSummary[]
}

export interface IdaProjectionMonthlyBreakupResponse {
  salMonth: number
  salYear: number
  monthLabel: string
  totalDays: number
  paidDays: number
  actualBasicPay: number
  oldDaRate: number
  newDaRate: number
  deltaDa: number
  employeeCpfArrear: number
  employerJcpfArrear: number
  employeeNpsArrear: number
  employerNpsArrear: number
  netMonthlyArrear: number
  employerCostMonthly: number
}

export type PensionScheme = 'CPF' | 'NPS'

export interface IdaProjectionEmployeeResponse {
  employeeId: number
  employeeCode: string
  fullName: string
  designation: string | null
  pensionScheme: PensionScheme
  totalMonthsCount: number
  totalGrossArrears: number
  totalEmployeeCpfArrear: number
  totalEmployerJcpfArrear: number
  totalEmployeeNpsArrear: number
  totalEmployerNpsArrear: number
  totalLeaveEncashmentArrear: number
  totalNetArrearPayable: number
  totalEmployerCost: number
  monthlyBreakups: IdaProjectionMonthlyBreakupResponse[]
}

// --- Payroll reporting (Phase 11) ---
export interface PfBucketSplitResponse {
  employeeEpf: number
  employerEpf: number
  employerEps: number
}

export interface AttendanceBreakdownResponse {
  totalCycleDays: number
  presentDays: number
  halfDays: number
  absentDays: number
  onLeaveDays: number
  holidayDays: number
  weeklyOffDays: number
  lopDays: number
}

export interface PayslipItemResponse {
  id: number
  salaryHeadId: number
  salaryHeadCode: string
  salaryHeadName: string
  amount: number
  causeRemarks: string | null
}

export interface PayslipSummaryResponse {
  payrollRunId: number
  cycleYear: number
  cycleMonth: number
  startDate: string
  endDate: string
  employeeId: number
  employeeCode: string
  employeeName: string
  basicPay: number
  totalEarnings: number
  totalDeductions: number
  employerContributions: number
  netPay: number
  taxDeductions: number
  attendance: AttendanceBreakdownResponse
  pfBucketSplit: PfBucketSplitResponse
  lineItems: PayslipItemResponse[]
}

export interface PayrollRunResponse {
  id: number
  cycleYear: number
  cycleMonth: number
  startDate: string
  endDate: string
  status: string
  finalizedBy: string | null
  finalizedAt: string | null
  runType: string
  isMigrated: boolean
  createdAt: string
}

// --- Payroll Batches (unified Payroll Computation Engine - PayrollBatchController) ---

export type PayrollBatchStatus = 'DRAFT' | 'CALCULATED' | 'HR_FINALIZED' | 'FINANCE_APPROVED' | 'REJECTED_TO_HR' | 'DISBURSED' | 'CANCELLED'
export type PayrollBatchType = 'REGULAR' | 'SUPPLEMENTARY'

export type PayrollBatchPaymentStatus = 'PENDING' | 'PROCESSING' | 'PAID' | 'FAILED'

export interface PayrollBatchResponse {
  id: number
  batchNo: string
  salMonth: number
  salYear: number
  financialYear: string
  status: PayrollBatchStatus
  batchType: PayrollBatchType
  payDate: string | null
  historicalImport: boolean
  totalEmployees: number
  totalGross: number
  totalDeductions: number
  totalNet: number
  hrFinalizedByEmployeeId: number | null
  hrFinalizedByName: string | null
  hrFinalizedAt: string | null
  hrRemarks: string | null
  financeApprovedByEmployeeId: number | null
  financeApprovedByName: string | null
  financeApprovedAt: string | null
  financeRemarks: string | null
  voucherRefNo: string | null
  disbursedByEmployeeId: number | null
  disbursedByName: string | null
  disbursedAt: string | null
  paymentStatus: PayrollBatchPaymentStatus
}

/** Payroll Workspace management dashboard - GET /v1/payroll/batches/dashboard. */
export interface PayrollDashboardAmountsResponse {
  salary: number
  allowances: number
  cea: number
  encashment: number
  gross: number
  tds: number
  professionalTax: number
  groupInsurance: number
  totalDeductions: number
  netPayment: number
  employerCpf: number
  pension: number
  employerNps: number
}

export interface PayrollDashboardResponse {
  cycleYear: number
  cycleMonth: number
  financialYear: string
  regionalOfficeId: number | null
  selectedBatchId: number | null
  selectedBatchStatus: PayrollBatchStatus | null
  cycleEmployeeCount: number
  disbursedYtd: number
  currentCycle: PayrollDashboardAmountsResponse
  financialYearToDate: PayrollDashboardAmountsResponse
}

/** Payroll Workspace Review & Edit / History & Audit tabs - GET /v1/payroll/batches/{id}/edit-logs. */
export interface PayrollEditLogResponse {
  id: number
  tranId: number
  employeeId: number
  employeeName: string
  empCode: string
  headCount: number
  oldAmount: number
  newAmount: number
  changeReason: string
  editedByEmployeeId: number | null
  editedByName: string | null
  editedAt: string
}

/** Payroll Workspace Salary Register tab - GET /v1/payroll/salary-register. selectedHeadAmount is populated only when a salaryHead filter was supplied. */
export interface SalaryRegisterRowResponse {
  tranId: number
  batchId: number
  employeeId?: number
  batchNo: string
  empCode: string
  employeeName: string
  regionalOfficeName: string | null
  placeOfPosting?: string | null
  designation?: string | null
  postHeld?: string | null
  salMonth: number
  salYear: number
  totalDays?: number
  penaltyDays?: number
  financialYear: string
  batchStatus: string
  grossAmount: number
  totalDeductions: number
  netAmount: number
  selectedHeadAmount: number | null
  salaryHeadAmounts?: Record<string, number>
}

export interface PayrollHeadLineResponse {
  headCount: number
  shortName: string
  description: string
  category: 'EARNING' | 'DEDUCTION' | 'STATUTORY'
  amount: number
}

export interface PayrollMonthlyHeadItemResponse {
  headCount: number
  amount: number
}

export interface PayrollMonthlyRecordResponse {
  tranId: number
  empCode: string
  employeeName: string
  month: number
  year: number
  basicPay: number
  grossAmount: number
  totalDeductions: number
  netAmount: number
  salaryHeld: boolean
  leaveEncashmentAmount: number
  tdsAmount: number
  tdsOverridden: boolean
  headItems: PayrollMonthlyHeadItemResponse[]
  fullHeadLines: PayrollHeadLineResponse[]
}

export interface PayrollBatchDetailsResponse {
  batch: PayrollBatchResponse
  records: PayrollMonthlyRecordResponse[]
}

export interface EditPayrollLineDto {
  headCount: number
  newAmount: number
  changeReason: string
}

export interface PayrollEditResponse {
  tranId: number
  changedHeads: PayrollHeadLineResponse[]
  grossAmount: number
  totalDeductions: number
  netAmount: number
}

export type PayrollReportType =
  | 'SUMMARY_SHEET'
  | 'CPF_SCHEDULE'
  | 'INCOME_TAX_SCHEDULE'
  | 'NPS_SCHEDULE'
  | 'PTAX_SCHEDULE'
  | 'COOPERATIVE_SCHEDULE'
  | 'RECREATION_CLUB_SCHEDULE'

export interface TabularReportResponse {
  columns: string[]
  rows: Record<string, unknown>[]
  totalElements: number
}

// --- ESS Salary Slips ---

export interface EssSalarySlipSummaryResponse {
  tranId: number
  month: number
  year: number
  batchNo: string
  grossAmount: number
  totalDeductions: number
  netAmount: number
  salaryHeld: boolean
}

export interface EssSalarySlipDetailResponse {
  tranId: number
  empCode: string
  employeeName: string
  designation: string | null
  month: number
  year: number
  grossAmount: number
  totalDeductions: number
  netAmount: number
  headLines: PayrollHeadLineResponse[]
}

// --- CPF ledger ---
export interface CpfBalanceLedgerResponse {
  employeeId: number
  employeeCode: string
  employeeFundBalance: number
  employerFundBalance: number
  pensionFundBalance: number
  lastDiversionDate: string | null
  updatedAt: string
}

// --- Disciplinary (Phase 11) ---
export interface DisciplinaryCaseResponse {
  id: number
  caseNumber: string
  employeeId: number
  employeeCode: string
  caseType: string
  status: string
  chargeSheetDate: string | null
  inquiryOfficerId: number | null
  inquiryOfficerCode: string | null
  penaltyType: string | null
  penaltyEffectiveFrom: string | null
  penaltyEffectiveTo: string | null
  remarks: string | null
  createdAt: string
  updatedAt: string
}

export interface DisciplinaryCaseRequest {
  caseNumber: string
  employeeId: number
  caseType: string
}

export interface DisciplinaryStageUpdateRequest {
  targetStatus: string
  chargeSheetDate?: string | null
  inquiryOfficerId?: number | null
  penaltyType?: string | null
  penaltyEffectiveFrom?: string | null
  penaltyEffectiveTo?: string | null
  remarks?: string | null
}

// --- Audit log (Phase 11) ---
export interface AuditLogResponse {
  id: number
  entityName: string
  entityId: number
  action: 'CREATE' | 'UPDATE' | 'DELETE'
  actingUsername: string | null
  clientIp: string | null
  beforeState: string | null
  afterState: string | null
  createdAt: string
}

// --- Legacy migration (Phase 9) ---
export interface RejectedRowSummary {
  stagingId: number
  identifier: string
  rejectionReason: string
}

export interface CategoryStatus {
  category: string
  pendingCount: number
  promotedCount: number
  rejectedCount: number
  rejectedRows: RejectedRowSummary[]
}

// --- Holidays (HolidayController) ---
export type HolidayType = 'GAZETTED' | 'RESTRICTED'

export interface HolidayResponse {
  id: number
  holidayDate: string
  name: string
  holidayType: HolidayType
  /** Null (or "CENTRAL") applies nationally/to every location. */
  state: string | null
  createdAt: string
  updatedAt: string
}

/** GET /holidays/my-calendar - the union of national, the caller's state-specific gazetted, and restricted holidays available at their posting location, for one calendar month. */
export interface HolidayCalendarResponse {
  officeLabel: string
  state: string | null
  holidays: HolidayResponse[]
  upcomingHolidayDate: string | null
  upcomingHolidayName: string | null
}

// --- State-wise Holiday & RH Management Publisher (HolidayMasterController, /api/v1/master/holidays) ---
export interface StateOptionResponse {
  stateCode: string
  stateName: string
}

/** stateCode "ALL" means national/Central scope (stateName "All India / Central"); otherwise the specific state code/name this row applies to. */
export interface HolidayMasterRow {
  id: number
  holidayDate: string
  holidayName: string
  holidayType: HolidayType
  isRestricted: boolean
  stateCode: string
  stateName: string
  description: string | null
}

/** stateCodes: ["ALL"] (or every currently-active state code) persists one national row; otherwise fans out into one row per code. */
export interface HolidayMasterCreateRequest {
  holidayName: string
  holidayDate: string
  holidayType: HolidayType
  stateCodes: string[]
  description: string | null
}

/** Edits one already-persisted (single-state) row - stateCode "ALL" re-scopes it to national. */
export interface HolidayMasterUpdateRequest {
  holidayName: string
  holidayDate: string
  holidayType: HolidayType
  stateCode: string
  description: string | null
}

export interface HolidayBulkUploadResult {
  totalRows: number
  createdRows: number
  errors: string[]
}

export interface LegacyMigrationStatusResponse {
  categories: CategoryStatus[]
}

// --- Employee 360 (EmployeeController.get360) ---
export interface Employee360Response {
  employeeId: number
  cpfAcNo: string | null
  employeeCode: string
  fullName: string
  salutation: string
  dateOfBirth: string
  age: number | null
  gender: string
  maritalStatus: string
  bloodGroup: string | null
  panNumber: string
  aadhaarRefNumber: string | null
  personalEmail: string
  officialEmail: string | null
  personalMobile: string
  officialMobile: string | null
  employmentStatus: string
  dateOfJoining: string
  employmentCategory: string | null
  compensationTierSummary: string | null
  regularBasicPay: number | null
  dailyWageRate: number | null
  fixedLumpSumMonthly: number | null
  monthlyCtc: number | null
  outsourcedVendorName: string | null
  currentPostId: number | null
  currentPostCode: string | null
  currentPostTitle: string | null
  currentAssignmentType: string | null
  postAssignmentStartDate: string | null
  departmentCode: string | null
  departmentName: string | null
  designationCode: string | null
  designationTitle: string | null
  scaleGrade: string | null
  roCode: string | null
  roName: string | null
  dpcCode: string | null
  dpcName: string | null
  activeBankName: string | null
  activeBankBranch: string | null
  activeBankAccountNo: string | null
  activeBankIfsc: string | null
  bankVerificationStatus: string | null
  socialCategory: string | null
  isPwbd: boolean | null
  disabilityType: string | null
  superannuationDate: string | null
  isBoardDirector: boolean | null
  superannuationCalculationBasis: string | null
  pensionSettlementStatus: string | null
}

// --- PIMS Reporting Hub (PimsReportController / IncrementController) ---
export interface PimsReportFilter {
  departmentId?: number | null
  designationId?: number | null
  roId?: number | null
  dpcId?: number | null
  employmentCategory?: string | null
  socialCategory?: string | null
  recruitmentMode?: string | null
  months?: number | null
  columns?: string[] | null
  search?: string | null
  /** Increment Due List's "Increment Month" filter (1-12, null = All Months) - matched against the employee's date-of-joining anniversary month. */
  incrementMonth?: number | null
}

export interface CadreStrengthRow {
  locationType: string
  sanctioned: number
  occupied: number
  vacant: number
  frozen: number
  occupancyPercentage: number
}

export interface CadreStrengthReportResponse {
  byLocation: CadreStrengthRow[]
  overall: CadreStrengthRow
}

export interface SuperannuationForecastEntry {
  employeeId: number
  employeeCode: string
  employeeName: string
  departmentName: string | null
  designationTitle: string | null
  dateOfBirth: string
  superannuationDate: string
  isBoardDirector: boolean
  calculationBasis: string | null
  monthsRemaining: number
}

export interface SuperannuationWindowSummary {
  months: number
  count: number
}

export interface SuperannuationReportResponse {
  windowSummary: SuperannuationWindowSummary[]
  entries: SuperannuationForecastEntry[]
}

export interface ReservationRosterRow {
  socialCategory: string
  recruitmentStream: string
  count: number
  representationPercentage: number
  statutoryTargetPercentage: number | null
}

export interface ReservationRosterReportResponse {
  rows: ReservationRosterRow[]
  pwbdCount: number
  pwbdPercentage: number
  totalEmployees: number
}

export interface ManpowerTierRow {
  employmentCategory: string
  costBasis: string
  headcount: number
  totalCost: number
  averageCost: number
}

export interface Manpower4TierReportResponse {
  tiers: ManpowerTierRow[]
  totalHeadcount: number
  totalOutsourcedVendorBilling: number
}

export interface AparMatrixRow {
  appraiseeEmployeeId: number
  appraiseeEmployeeCode: string
  appraiseeName: string
  postTitle: string
  assignmentType: string
  assignmentStartDate: string | null
  reportingOfficerName: string | null
  reviewingOfficerName: string | null
  acceptingOfficerName: string | null
  dualChargeOver90Days: boolean
}

export interface AparMatrixReportResponse {
  rows: AparMatrixRow[]
  dualChargeOver90DaysCount: number
}

export interface IncrementDueEntry {
  employeeId: number
  employeeCode: string
  employeeName: string
  payScaleGrade: string | null
  currentBasicPay: number
  incrementAmount: number
  newBasicPay: number
  atStagnationCeiling: boolean
  isWithheld: boolean
  withheldReason: string | null
}

export interface IncrementBatchProcessRequest {
  employeeIds: number[]
  orderNumber: string
  orderDate: string
  remarks?: string | null
}

export interface IncrementBatchProcessResponse {
  processedCount: number
  skippedCount: number
  skippedReasons: string[]
}

// --- Basic Pay Management (BasicPayManagementService / BasicPayManagementController) ---

export interface BasicPayRegisterEntry {
  employeeId: number
  employeeCode: string
  employeeName: string
  designation: string | null
  grade: string | null
  basicPay: number
  effectiveDate: string
  lastPayEvent: string
  status: string
}

export interface BasicPayHistoryEntry {
  eventDate: string
  effectiveDate: string
  eventLabel: string
  oldBasicPay: number | null
  revisedBasicPay: number
  sourceReference: string | null
  remarks: string | null
}

export type BasicPayIncrementType = 'REGULAR' | 'HELD'
export type BasicPayEligibility = 'REGULAR_ELIGIBLE' | 'HELD_ELIGIBLE' | 'ALREADY_EFFECTED' | 'EXCEPTION'

export interface BasicPayEligibleIncrementEntry {
  employeeId: number
  employeeCode: string
  employeeName: string
  grade: string | null
  attendanceReference: string | null
  incrementDueDate: string
  effectiveDate: string | null
  currentBasicPay: number
  incrementAmount: number | null
  newBasicPay: number | null
  eligibility: BasicPayEligibility
  incrementType: BasicPayIncrementType | null
  selectable: boolean
  remarks: string | null
}

export interface BasicPayIncrementBatchSubmitRequest {
  incrementMonth: number
  incrementYear: number
  employeeIds: number[]
}

export type BasicPayBatchOperationStatus = 'WAITING' | 'PROCESSING' | 'COMPLETED' | 'FAILED'

export interface BasicPayIncrementBatchSummary {
  batchId: number
  batchNumber: string
  incrementMonth: number
  incrementYear: number
  runAt: string
  runByEmployeeName: string | null
  runByDesignation: string | null
  effectedCount: number | null
  heldCount: number | null
  orderReference: string | null
  status: BasicPayBatchOperationStatus
  serviceBookStatus: BasicPayBatchOperationStatus
  payrollBasicStatus: BasicPayBatchOperationStatus
  orderStatus: BasicPayBatchOperationStatus
}

export interface BasicPayIncrementBatchItemDetail {
  employeeCode: string
  employeeName: string
  attendanceReference: string | null
  effectiveDate: string
  oldBasicPay: number
  newBasicPay: number
  incrementType: BasicPayIncrementType
  status: string
  orderReference: string | null
  remarks: string | null
}

export interface BasicPayIncrementBatchDetail {
  batch: BasicPayIncrementBatchSummary
  items: BasicPayIncrementBatchItemDetail[]
}

export interface BasicPayGenerateOrderRequest {
  orderReference: string
}

export interface TabularReportResponse {
  columns: string[]
  rows: Record<string, unknown>[]
  totalElements: number
}

export interface AdHocReportRequest {
  columns: string[]
  filter?: PimsReportFilter | null
  page?: number | null
  size?: number | null
}

export type ReportExportFormat = 'XLSX' | 'PDF'

export interface ReportExportRequest {
  reportType: string
  format: ReportExportFormat
  filter?: PimsReportFilter | null
}

// --- Functional & Statutory Role Management Subsystem (PIMS/ALMS) ---
export type RoleCategory = 'FUNCTIONAL' | 'STATUTORY' | 'GOVERNANCE' | 'TRUST'

export interface FunctionalRoleMasterResponse {
  id: string
  roleCode: string
  roleName: string
  roleCategory: RoleCategory
  hasFinancialDelegation: boolean
  hasAdministrativeDelegation: boolean
  active: boolean
  createdAt: string
}

export interface FunctionalRoleAssignmentResponse {
  id: string
  roleId: string
  roleCode: string
  roleName: string
  roleCategory: RoleCategory
  employeeId: number
  employeeCode: string
  employeeName: string
  designationTitle: string
  departmentId: number | null
  departmentName: string | null
  officeId: number | null
  officeName: string | null
  zoneCode: string | null
  officeOrderRef: string
  orderDate: string
  validFrom: string
  validTo: string | null
  isPrimaryRole: boolean
  active: boolean
  createdAt: string
}

export interface FunctionalRoleAssignmentRequest {
  roleId: string
  employeeId: number
  departmentId?: number | null
  officeId?: number | null
  zoneCode?: string | null
  officeOrderRef: string
  orderDate: string
  validFrom: string
  validTo?: string | null
  isPrimaryRole: boolean
}

// --- Shift Master (Master Data Console) ---
export type ShiftApplicableOfficeType = 'HEAD_OFFICE' | 'REGIONAL_OFFICE' | 'DPC'

export interface ShiftMasterResponse {
  id: number
  shiftCode: string
  shiftName: string
  /** "HH:mm:ss" (LocalTime) */
  startTime: string
  endTime: string
  gracePeriodMinutes: number
  crossesMidnight: boolean
  /** Minimum worked minutes to count as a full/half day - null if not configured for this shift. */
  fullDayMinutes: number | null
  halfDayMinutes: number | null
  /** Which office type this shift is meant for (informational only) - null for a shift not tied to one, e.g. a watchmen rotation. */
  applicableOfficeType: ShiftApplicableOfficeType | null
  active: boolean
  createdAt: string
  updatedAt: string
}

export interface ShiftMasterRequest {
  shiftCode: string
  shiftName: string
  startTime: string
  endTime: string
  gracePeriodMinutes: number
  crossesMidnight: boolean
  fullDayMinutes?: number | null
  halfDayMinutes?: number | null
  applicableOfficeType?: ShiftApplicableOfficeType | null
  active: boolean
}

// --- Movement Lifecycle: Transfer / Promotion / Release / Joining Report (MovementLifecycleController, /api/v1/pims/movements) ---
export type MovementOrderType = 'TRANSFER' | 'PROMOTION' | 'TRANSFER_CUM_PROMOTION'
export type TransferNature = 'ADMINISTRATIVE' | 'OWN_REQUEST' | 'MUTUAL'
export type SessionType = 'FORENOON' | 'AFTERNOON'
export type MovementStatus = 'ORDERED' | 'RELIEVED' | 'JOINED'
export type JoiningStatus = 'NOT_SUBMITTED' | 'PENDING_VERIFICATION' | 'CLARIFICATION_REQUESTED' | 'ACCEPTED' | 'REJECTED'
export type PayrollSyncStatus = 'PENDING' | 'PROCESSED' | 'LPC_ISSUED' | 'LPC_ACCEPTED'

export interface EmployeeMovementRecordResponse {
  id: number
  orderId: number
  orderType: MovementOrderType
  orderRefNo: string
  orderDate: string
  orderEffectiveDate: string | null

  employeeId: number
  employeeName: string
  employeeCode: string

  transferNature: TransferNature
  transferBenefitAdmissible: boolean
  requestApplicationRef: string | null
  requestReason: string | null

  fromOfficeName: string
  fromDpcName: string | null
  fromDepartmentName: string | null
  fromDesignationTitle: string
  fromPayScale: string | null
  toOfficeName: string
  toDpcName: string | null
  toDepartmentName: string | null
  toDesignationTitle: string
  toPayScale: string | null
  stationDistanceKm: number
  promotionalBasicPay: number | null

  releaseOrderRef: string | null
  releaseDate: string | null
  releaseSession: SessionType | null
  releasedAtDbTimestamp: string | null

  joiningReportNo: string | null
  joiningDate: string | null
  joiningDbTimestamp: string | null
  joiningSession: SessionType | null
  joiningLatitude: number | null
  joiningLongitude: number | null
  joiningGpsAccuracy: number | null
  joiningDistanceMeters: number | null
  geoVerified: boolean
  joiningRemarks: string | null

  admissibleJtDays: number
  joiningTimeAvailedDays: number
  unavailedJtDays: number
  elCreditedDays: number
  elCredited: boolean

  probationPeriodMonths: number
  probationEndDate: string | null

  payrollSyncStatus: PayrollSyncStatus
  lpcNumber: string | null
  effectivePayFixationDate: string | null
  excessTransitLwpDays: number

  movementStatus: MovementStatus
  joiningStatus: JoiningStatus
  approvedByOfficerName: string | null
  approvedAt: string | null

  clarificationRemarks: string | null
  clarificationRequestedByName: string | null
  clarificationRequestedAt: string | null
  resubmissionCount: number
  resubmittedAt: string | null

  lpcIssueDate: string | null
  lpcSignatoryName: string | null
  lpcSignatoryDesignation: string | null
}

export interface ClarificationRequest {
  remarks: string
}

/** Each station (from/to) is exactly one of an office or a DPC - see MovementOrderCreateRequest.java's javadoc. */
export interface MovementOrderCreateRequest {
  orderType: MovementOrderType
  orderRefNo: string
  orderDate: string
  effectiveDate?: string | null
  sanctionedByRole?: string | null
  signedByEmployeeId?: number | null

  employeeId: number
  transferNature: TransferNature
  transferBenefitAdmissible: boolean
  requestApplicationRef?: string | null
  requestReason?: string | null

  fromOfficeId?: number | null
  fromDpcId?: number | null
  fromDepartmentId?: number | null
  fromDesignationId: number
  fromPayScale?: string | null
  toOfficeId?: number | null
  toDpcId?: number | null
  toDepartmentId?: number | null
  toDesignationId: number
  toPayScale?: string | null
  stationDistanceKmOverride?: number | null
  promotionalBasicPay?: number | null
  probationPeriodMonths?: number | null
}

export interface MovementReleaseRequest {
  releaseOrderRef: string
  releaseDate: string
  releaseSession: SessionType
}

/** joiningDate/session/dbTimestamp are never sent - the server evaluates them from the database clock. */
export interface JoiningReportRequest {
  joiningReportNo: string
  latitude?: number | null
  longitude?: number | null
  accuracyMeters?: number | null
  remarks?: string | null
}

export interface JoiningDecisionRequest {
  approve: boolean
  remarks?: string | null
}

export interface PayrollMovementInputResponse {
  id: number
  movementId: number
  employeeId: number
  employeeName: string
  employeeCode: string
  payMonth: number
  payYear: number
  releasingOfficeName: string | null
  releasingOfficeDays: number
  receivingOfficeName: string | null
  receivingOfficeDays: number
  revisedBasicPay: number | null
  revisedHraTier: 'X' | 'Y' | 'Z' | null
  transitJtDays: number
  transitLwpDays: number
  payrollApplied: boolean
  lpcNumber: string | null
  payrollSyncStatus: PayrollSyncStatus
}

// --- Separated Staff (GET /v1/employees/separated) ---
export interface SeparatedEmployeeResponse {
  id: number
  employeeCode: string
  cpfAcNo: string | null
  fullName: string
  separationType: string | null
  separationDate: string | null
  lastDesignation: string | null
  lastDepartment: string | null
  lastRo: string | null
  lastBasicPay: number | null
  lastScaleGrade: string | null
  pensionSettlementStatus: string | null
  clearanceStatus: string | null
  settlementStatus: string | null
}

// --- Exit Formalities / Clearance (ExitClearanceController) ---
export type SeparationType = 'SUPERANNUATION' | 'RESIGNATION' | 'VRS' | 'DECEASED' | 'TERMINATED'
export type ExitClearanceStatus = 'INITIATED' | 'CLEARANCE_IN_PROGRESS' | 'CLEARANCES_COMPLETED' | 'RELEASE_ORDER_ISSUED' | 'CANCELLED'
export type ExitClearanceDepartment = 'ESTABLISHMENT' | 'VIGILANCE' | 'ESTATE' | 'IT' | 'FINANCE' | 'STORES' | 'CPF_TRUST'
export type ExitClearanceItemStatus = 'PENDING' | 'CLEARED' | 'REJECTED_WITH_DUES'

export interface ExitClearanceItemResponse {
  id: number
  departmentCode: ExitClearanceDepartment
  status: ExitClearanceItemStatus
  duesRecoveryAmount: number | null
  remarks: string | null
  clearedByUserId: number | null
  clearedAt: string | null
}

export interface ExitClearanceRequestResponse {
  id: number
  employeeId: number
  employeeCode: string
  employeeFullName: string
  separationType: SeparationType
  initiatedDate: string
  targetReleaseDate: string
  status: ExitClearanceStatus
  releaseOrderRefNo: string | null
  releaseOrderDate: string | null
  remarks: string | null
  items: ExitClearanceItemResponse[]
}

export interface ExitClearanceInitiateRequest {
  employeeId: number
  separationType: SeparationType
  targetReleaseDate: string
  remarks?: string | null
}

export interface ExitClearanceItemUpdateRequest {
  status: ExitClearanceItemStatus
  duesRecoveryAmount?: number | null
  remarks?: string | null
}

export interface ExitClearanceFinalizeRequest {
  releaseOrderRefNo: string
  releaseOrderDate: string
}

// --- Terminal Settlement (TerminalSettlementController) ---
export type TerminalSettlementStatus = 'DRAFT' | 'AUDITED' | 'APPROVED' | 'DISBURSED' | 'REVERSED'
export type BeneficiaryType = 'SELF' | 'NOMINEE' | 'LEGAL_HEIR'

export interface TerminalSettlementBeneficiaryResponse {
  id: number
  beneficiaryType: BeneficiaryType
  beneficiaryName: string
  relationship: string
  sharePercentage: number
  allocatedAmount: number
  bankAccountNo: string
  bankIfsc: string
  bankName: string | null
  panNumber: string | null
}

export interface TerminalSettlementBeneficiaryRequest {
  beneficiaryType: BeneficiaryType
  beneficiaryName: string
  relationship: string
  sharePercentage: number
  allocatedAmount: number
  bankAccountNo: string
  bankIfsc: string
  bankName?: string | null
  panNumber?: string | null
}

/** id/status are null for a not-yet-saved preview (GET /preview/:employeeId). */
export interface TerminalSettlementResponse {
  id: number | null
  employeeId: number
  separationType: SeparationType
  separationDate: string
  lastBasicPay: number
  daRatePercentage: number
  daAmount: number
  monthlyEmoluments: number
  qualifyingServiceYears: number
  qualifyingServiceMonths: number
  roundedQualifyingYears: number
  elBalanceAtRetirement: number
  hplBalanceAtRetirement: number
  elDaysEncashed: number
  hplDaysEncashed: number
  leaveEncashmentElAmount: number
  leaveEncashmentHplAmount: number
  totalLeaveEncashment: number
  gratuityAmount: number
  isDeathGratuity: boolean
  cpfEmployeeBalance: number
  cpfEmployerBalance: number
  cpfVpfBalance: number
  cpfAccruedInterest: number
  totalCpfPayable: number
  grossTerminalDues: number
  totalRecoveriesDeductions: number
  netTerminalPayable: number
  status: TerminalSettlementStatus | null
  beneficiaries: TerminalSettlementBeneficiaryResponse[]
}

export interface TerminalSettlementGenerateRequest {
  separationType: SeparationType
  separationDate: string
  clearanceRequestId?: number | null
  cpfAccruedInterest?: number | null
}

// --- JCI Payroll Engine master configuration (PayrollMasterController, /api/v1/payroll/masters) ---
// CityClass ('X'|'Y'|'Z') is already declared above (Regional Office section) - reused here as-is.

/** No designationId - the live payroll_transport_allowance_rates table keys a rate by grade scale + city class only. */
export interface TransportAllowanceResponse {
  id: number
  gradeScaleId: number | null
  scaleCode: string | null
  cityClass: CityClass
  baseRate: number
  effectiveFrom: string
  createdAt: string
}

export interface TransportAllowanceRequest {
  gradeScaleId: number
  cityClass: CityClass
  baseRate: number
  effectiveFrom: string
}

export interface ProcurementAllowanceResponse {
  id: number
  designationId: number
  designationTitle: string
  monthlyAllowance: number
  effectiveFrom: string
  effectiveTo: string | null
  createdAt: string
}

export interface ProcurementAllowanceRequest {
  designationId: number
  monthlyAllowance: number
  effectiveFrom: string
}

export interface PtaxSlabResponse {
  id: number
  stateCode: string
  slabMin: number
  slabMax: number | null
  taxAmount: number
  specialMonth: number | null
  specialMonthTax: number | null
  effectiveFrom: string
  effectiveTo: string | null
  createdAt: string
}

export interface PtaxSlabRequest {
  stateCode: string
  slabMin: number
  slabMax: number | null
  taxAmount: number
  specialMonth: number | null
  specialMonthTax: number | null
  effectiveFrom: string
}

export type SalaryHeadEffectType = 'EARNING' | 'DEDUCTION' | 'NO_EFFECT'

/** headCount is the catalog's own primary key (not a display-order field) - see SalaryHead.java's javadoc. */
export interface SalaryHeadResponse {
  headCount: number
  description: string
  shortName: string
  effectType: SalaryHeadEffectType
  isVariable: boolean
  applicableFor: string
  salSlipVis: number | null
  basicDependent: boolean
  refAccountCode: string | null
}

/** PUT /api/v1/payroll/masters/salary-heads/{headCount} - every catalog field except headCount itself is editable. */
export interface SalaryHeadUpdateRequest {
  description: string
  shortName: string
  effectType: SalaryHeadEffectType
  isVariable: boolean
  applicableFor: string
  salSlipVis: number
  basicDependent: boolean
  refAccountCode: string
}

export interface StatutoryHeadResponse {
  statHeadCount: number
  statHeadDescr: string
  statHeadShortName: string
}

/** PUT /api/v1/payroll/masters/statutory-heads/{statHeadCount}. */
export interface StatutoryHeadUpdateRequest {
  description: string
  shortName: string
}

export type NpsDeclarationStatus = 'ACTIVE' | 'SUPERSEDED' | 'CANCELLED'

export interface NpsDeclarationResponse {
  id: number
  employeeId: number
  employeeCode: string
  employeeName: string
  financialYear: string
  npsPercentage: number
  effectiveFrom: string
  status: NpsDeclarationStatus
  remarks: string | null
  createdAt: string
}

/** npsPercentage must be within [3.00, 10.00]. */
export interface NpsDeclarationRequest {
  employeeId: number
  npsPercentage: number
  remarks?: string | null
}

// --- NPS Declaration Desk & HR Compliance Dashboard (NpsDeclarationController, /api/v1/payroll/declarations/nps) ---
export interface NpsPreviewResponse {
  employeeId: number
  employeeCode: string
  employeeName: string
  basicPay: number
  dearnessAllowance: number
  currentFinancialYear: string
  alreadyDeclaredForCurrentFy: boolean
  currentFyDeclaration: NpsDeclarationResponse | null
  history: NpsDeclarationResponse[]
}

export interface NpsSubmittedRow {
  employeeId: number
  employeeCode: string
  employeeName: string
  officeOrDpc: string | null
  declaredPercentage: number
  monthlyDeduction: number | null
  submissionDate: string
  remarks: string | null
}

export interface NpsPendingRow {
  employeeId: number
  employeeCode: string
  employeeName: string
  officeOrDpc: string | null
}

export interface NpsAdminSummaryResponse {
  financialYear: string
  submitted: NpsSubmittedRow[]
  pending: NpsPendingRow[]
}

// --- Employee Tax Regime Declaration (EssTaxRegimeDeclarationController, /api/v1/self-service/tax-regime-declaration) ---
export type TaxRegimeType = 'OLD' | 'NEW'

/** selectedRegime is always populated (NEW when the employee never declared) - use `declared` to tell an actual NEW election apart from that default. */
export interface TaxRegimeDeclarationStatusResponse {
  employeeId: number
  employeeCode: string
  financialYear: string
  assessmentYear: string
  selectedRegime: TaxRegimeType
  declared: boolean
  declaredAt: string | null
  remarks: string | null
  declarationsOpen: boolean
  opensAt: string
  deadline: string
}

export interface TaxRegimeDeclarationRequest {
  selectedRegime: TaxRegimeType
  remarks?: string | null
}

// --- HRA Rate Master (PayrollMasterController, /api/v1/payroll/masters/hra-rates) ---
export interface PayrollHraRateResponse {
  id: number
  cityClass: CityClass
  ratePercentage: number
  minAmount: number
  effectiveFrom: string
  effectiveTo: string | null
  remarks: string | null
  createdAt: string
  updatedAt: string
}

export interface PayrollHraRateRequest {
  cityClass: CityClass
  ratePercentage: number
  minAmount: number
  effectiveFrom: string
  effectiveTo?: string | null
  remarks?: string | null
}

// --- Employee Company Accommodation / Quarter Allotments (EmployeeQuarterAllotmentController,
// /api/v1/employees/{employeeId}/quarter-allotments) - address-based (JCI leases/provides
// accommodation at an address, it does not own quarters in an estate). ---
export type QuarterAllotmentStatus = 'OCCUPIED' | 'VACATED' | 'SURRENDERED' | 'CANCELLED'

export interface QuarterAllotmentResponse {
  id: number
  employeeId: number
  allotmentOrderNo: string | null
  addressLine1: string
  addressLine2: string | null
  city: string | null
  stateCode: string | null
  pincode: string | null
  syncCurrentAddress: boolean
  licenseFee: number
  waterCharges: number
  electricCharges: number
  allottedFrom: string
  vacatedOn: string | null
  status: QuarterAllotmentStatus
  remarks: string | null
  createdAt: string
  updatedAt: string
}

/** When syncCurrentAddress is true, this address also overwrites the employee's PRESENT address on save. */
export interface QuarterAllotmentRequest {
  allotmentOrderNo?: string | null
  addressLine1: string
  addressLine2?: string | null
  city: string
  stateCode: string
  pincode: string
  syncCurrentAddress: boolean
  licenseFee: number
  waterCharges: number
  electricCharges: number
  allottedFrom: string
  vacatedOn?: string | null
  status: QuarterAllotmentStatus
  remarks?: string | null
}

// --- Vehicle Allotment Transaction Management (EmployeeVehicleAllotmentController,
// /api/v1/employees/{employeeId}/vehicle-allotments) ---
export type VehicleAllotmentStatus = 'ACTIVE' | 'SURRENDERED' | 'TRANSFERRED' | 'CANCELLED'

export interface VehicleAllotmentResponse {
  id: number
  employeeId: number
  allotmentOrderNo: string | null
  vehicleRegNo: string
  vehicleMakeModel: string | null
  driverProvided: boolean
  personalUseAllowed: boolean
  deductionApplicable: boolean
  monthlyDeductionAmount: number
  allottedFrom: string
  surrenderedOn: string | null
  status: VehicleAllotmentStatus
  remarks: string | null
  createdAt: string
  updatedAt: string
}

export interface VehicleAllotmentRequest {
  allotmentOrderNo?: string | null
  vehicleRegNo: string
  vehicleMakeModel?: string | null
  driverProvided: boolean
  personalUseAllowed: boolean
  deductionApplicable: boolean
  monthlyDeductionAmount: number
  allottedFrom: string
  remarks?: string | null
}

export interface VehicleAllotmentSurrenderRequest {
  surrenderedOn: string
  remarks?: string | null
}

// --- Statutory Parameters console (PayrollMasterController, /api/v1/payroll/masters/statutory-parameters) ---
export type StatutoryParamValueType = 'DECIMAL' | 'PERCENTAGE' | 'AMOUNT'

export interface StatutoryParameterResponse {
  id: number
  paramKey: string
  paramName: string
  paramValue: number
  valType: StatutoryParamValueType
  effectiveFrom: string
  effectiveTo: string | null
  remarks: string | null
  updatedAt: string
}

export interface StatutoryParameterReviseRequest {
  newValue: number
  newEffectiveFrom: string
  remarks?: string | null
}

// --- Deputation & Suspension lifecycle / PIMS Reporting Hub "Deputed Staff" & "Suspended Staff" tabs ---
export type DeputationDirection = 'DEPUTATION_OUT' | 'DEPUTATION_IN'
export type DeputationStatus = 'ACTIVE' | 'REPATRIATED'
export type PayOption = 'PARENT_CADRE_BASIC_PLUS_DEP_ALLOWANCE' | 'FOREIGN_POST_PAY_SCALE'
export type LspcBorneBy = 'BORROWING_ORG' | 'LENDING_ORG'

export interface DeputedStaffReportDto {
  employeeId: number
  empCode: string
  employeeName: string
  cadre: string | null
  designation: string | null
  deputationDirection: DeputationDirection
  organizationName: string
  organizationType: string
  postingStation: string
  isSameStation: boolean
  periodFrom: string
  periodTo: string
  extensionValidUpTo: string | null
  payOption: PayOption
  deputationAllowanceRate: number
  deputationAllowanceCap: number
  lspcApplicable: boolean
  lspcBorneBy: LspcBorneBy
  lspcMonthlyRate: number
  status: DeputationStatus
}

export interface DeputedStaffReportResponse {
  rows: DeputedStaffReportDto[]
  totalDeputedOut: number
  totalDeputedIn: number
  dueForRepatriationThisQuarter: number
}

export type SuspensionStatus = 'UNDER_SUSPENSION' | 'REVOKED'
export type RegularizationType = 'REINSTATED' | 'DISMISSED' | 'COMPULSORILY_RETIRED'
export type NecStatus = 'VERIFIED' | 'PENDING_VERIFICATION' | 'NOT_SUBMITTED'

export interface SuspendedStaffReportDto {
  employeeId: number
  empCode: string
  employeeName: string
  cadre: string | null
  designation: string | null
  hqStation: string
  suspensionOrderNo: string
  suspensionOrderDate: string
  effectiveFrom: string
  daysUnderSuspension: number
  currentSubsistencePercentage: number
  isReviewOverdue: boolean
  currentMonthNecStatus: NecStatus
  status: SuspensionStatus
  regularizationType: RegularizationType | null
}

export interface SuspendedStaffReportResponse {
  rows: SuspendedStaffReportDto[]
  totalUnderSuspension: number
  pendingNecThisMonth: number
  pending90DayReviews: number
}

// --- CPF Trust: Incoming Fund Transfer-In (CpfTrustController) ---
export type IncomingTransferStatus = 'SUBMITTED' | 'VERIFIED_BY_TRUST' | 'CREDITED_TO_LEDGER' | 'REJECTED'
export type IncomingTransferType = 'PF_ONLY' | 'PENSION_ONLY' | 'PF_AND_PENSION'
export type IncomingTransferPaymentMode = 'CHEQUE' | 'DEMAND_DRAFT' | 'NEFT' | 'RTGS' | 'OTHER'
// PastServiceOrganizationType is already declared above (Past Service Records section) - reused here as-is,
// since employee_incoming_fund_transfers.source_organization_type shares the exact same enum.

export interface IncomingFundTransferRequest {
  employeeId: number
  pastServiceRecordId?: number | null
  sourceOrganizationName: string
  sourceOrganizationType: PastServiceOrganizationType
  transferType: IncomingTransferType
  relievingDate: string
  jciJoiningDate: string
  paymentMode: IncomingTransferPaymentMode
  instrumentOrUtrNo: string
  instrumentDate: string
  bankRealizationDate: string
  bankAccountCode: string
  eeCpfPrincipal: number
  eeCpfInterest: number
  erJcpfPrincipal: number
  erJcpfInterest: number
  vpfPrincipal: number
  vpfInterest: number
  totalCpfTransferred: number
  /** Short scheme code (EPS-95, NPS, ...) - max 10 chars. */
  pensionScheme: string
  pensionCorpusAmount?: number | null
  pranOrPpoNo?: string | null
  pastQualifyingServiceYears?: number | null
  pastQualifyingServiceDays?: number | null
  gratuityTransferredAmount?: number | null
  gratuityServiceCounted: boolean
  annexureKDocRef?: string | null
  sanctionOrderNo?: string | null
  sanctionDate?: string | null
  createdByEmployeeId?: number | null
}

export interface IncomingFundTransferResponse {
  id: number
  transferReferenceNo: string
  employeeId: number
  employeeCode: string
  employeeName: string
  pastServiceRecordId: number | null
  sourceOrganizationName: string
  sourceOrganizationType: PastServiceOrganizationType
  transferType: IncomingTransferType
  relievingDate: string
  jciJoiningDate: string
  paymentMode: IncomingTransferPaymentMode
  instrumentOrUtrNo: string
  instrumentDate: string
  bankRealizationDate: string
  bankAccountCode: string
  eeCpfPrincipal: number
  eeCpfInterest: number
  erJcpfPrincipal: number
  erJcpfInterest: number
  vpfPrincipal: number
  vpfInterest: number
  totalCpfTransferred: number
  pensionScheme: string
  pensionCorpusAmount: number
  pranOrPpoNo: string | null
  pastQualifyingServiceYears: number
  pastQualifyingServiceDays: number
  gratuityTransferredAmount: number
  gratuityServiceCounted: boolean
  annexureKDocRef: string | null
  sanctionOrderNo: string | null
  sanctionDate: string | null
  status: IncomingTransferStatus
  creditedAt: string | null
  creditedByEmployeeId: number | null
  rejectionRemarks: string | null
  createdAt: string
}

export interface CreditLedgerRequest {
  trustOfficerId: number
  remarks?: string | null
}

export interface RejectRemarksRequest {
  remarks: string
}

// --- CPF Trust: Member Passbook + Para 60(2) rate resolution + interim settlement (CpfTrustController) ---
export type CpfLedgerEntryType =
  | 'OPENING_BALANCE'
  | 'PAYROLL_MONTHLY'
  | 'DA_ARREAR'
  | 'TRANSFER_IN'
  | 'LOAN_WITHDRAWAL'
  | 'LOAN_REPAYMENT'
  | 'ANNUAL_INTEREST'
  | 'INTERIM_SETTLEMENT_INTEREST'
  | 'FINAL_SETTLEMENT'

/** Mirrors v_member_cpf_passbook (V80) - remarks is deliberately not included, the passbook display never shows it. */
export interface CpfTrustLedgerEntryResponse {
  id: number
  employeeId: number
  finYear: string
  salMonth: number | null
  salYear: number | null
  valueDate: string
  /** "Mon-YYYY", e.g. "Apr-2024" - derived from salMonth/salYear, falling back to valueDate. */
  displayPeriod: string
  entryType: CpfLedgerEntryType
  eeShareCredit: number
  eeShareDebit: number
  erShareCredit: number
  erShareDebit: number
  vpfCredit: number
  vpfDebit: number
  interestCredit: number
  totalCredit: number
  totalDebit: number
  /** Diversion / Loan Sanction this row - Refundable Loan (debits EE) and Non-Refundable Withdrawal (head-wise). */
  sancCpfLoan: number
  sancNrwEe: number
  sancNrwEr: number
  sancNrwVpf: number
  /** Loan Repayment this row - both credited to EE, see CpfLedgerSyncService. */
  loanRepayPrincipal: number
  loanRepayInterest: number
  runningEeBalance: number
  runningErBalance: number
  runningVpfBalance: number
  runningTotalBalance: number
  /** Outstanding Refundable Loan balance after this row. */
  runningLoanCpfBalance: number
  /** Cumulative Non-Refundable Withdrawals taken from each fund to date (never reduced). */
  runningNrwEeBalance: number
  runningNrwErBalance: number
  runningNrwVpfBalance: number
  payrollRunId: number | null
  transferId: number | null
  loanId: number | null
  isProvisionalRate: boolean
  rateApplied: number | null
  rateSourceFinYear: string | null
  referenceDocNo: string | null
  createdAt: string
}

/** GET /api/v1/payroll/trust/cpf/passbook/{employeeId}?finYear= - includes the FY's posted ledger plus, when
 * this FY's interest isn't posted yet, an in-memory-only shadow-accrual projection (accruedInterestFytd). */
export interface CpfPassbookResponse {
  employeeId: number
  finYear: string
  entries: CpfTrustLedgerEntryResponse[]
  ledgerBalance: number
  accruedInterestFytd: number
  effectiveTotalCorpus: number
  /** Current Outstanding Refundable Loan Balance, across all financial years - 0 if no CPF Trust loan has ever been disbursed. */
  outstandingLoanBalance: number
  rateApplied: number
  rateSourceFinYear: string
  isProvisionalRate: boolean
  provisionalNotice: string | null
}

// ================================================================================================
// CPF Passbook V2 - EPS display + Transaction Dispute (Parts 4-16/40 of the module spec).
// GET /api/v1/ess/cpf/passbook/... and /api/v1/ess/cpf/disputes/... - always employeeId-from-JWT,
// never a client-supplied employeeId param. See CpfSelfServicePassbookController/CpfSelfServiceDisputeController.
// ================================================================================================

export interface CpfContributionSummaryResponse {
  employeeContribution: number
  employerContribution: number
  epsContribution: number
  vpfContribution: number
  totalContribution: number
}

/** GET /api/v1/ess/cpf/passbook/summary?finYear= */
export interface CpfPassbookSummaryResponse {
  finYear: string
  auditedBalance: number
  accruedInterest: number
  effectiveCorpus: number
  outstandingLoan: number
  rateApplied: number
  rateSourceFinYear: string
  isProvisionalRate: boolean
  provisionalNotice: string | null
  contributionSummary: CpfContributionSummaryResponse
}

export type CpfDisputeCategory =
  | 'EMPLOYEE_CONTRIBUTION'
  | 'EMPLOYER_CONTRIBUTION'
  | 'EPS_CONTRIBUTION'
  | 'VPF_CONTRIBUTION'
  | 'INTEREST'
  | 'LOAN_SANCTION'
  | 'LOAN_REPAYMENT'
  | 'WITHDRAWAL'
  | 'TRANSACTION_MISSING'
  | 'BALANCE'
  | 'TRANSACTION_DATE'
  | 'OTHER'

/**
 * OPEN -> UNDER_REVIEW -> RESOLVED | REJECTED, OPEN -> UNDER_REVIEW -> CLARIFICATION_REQUIRED -> UNDER_REVIEW
 * -> (RESOLVED|REJECTED), OPEN -> WITHDRAWN. RESOLVED/REJECTED/WITHDRAWN are terminal.
 */
export type CpfDisputeStatus = 'OPEN' | 'UNDER_REVIEW' | 'CLARIFICATION_REQUIRED' | 'RESOLVED' | 'REJECTED' | 'WITHDRAWN'

/** Part 5.2/40 - the small "does this transaction have a dispute" badge, never the full dispute record. */
export interface CpfDisputeBadgeResponse {
  disputeId: number
  disputeNumber: string
  status: CpfDisputeStatus
}

/** Part 5 compact transaction row - GET /api/v1/ess/cpf/passbook/transactions. */
export interface CpfPassbookTransactionSummaryResponse {
  id: number
  transactionDate: string
  displayPeriod: string
  transactionType: CpfLedgerEntryType
  displayAmount: number
  isCredit: boolean
  dispute: CpfDisputeBadgeResponse | null
}

/** Part 5.1/26 full transaction detail - GET /api/v1/ess/cpf/passbook/transactions/{id}. */
export interface CpfPassbookTransactionDetailResponse {
  id: number
  finYear: string
  transactionDate: string
  postingDate: string
  displayPeriod: string
  transactionType: CpfLedgerEntryType
  source: string
  referenceDocNo: string | null
  contribution: {
    employeeCpf: number
    employerCpf: number
    eps: number
    vpf: number
    total: number
  }
  adjustment: {
    employeeDebit: number
    employerDebit: number
    vpfDebit: number
    loanSanctioned: number
    loanPrincipalRepaid: number
    loanInterestRepaid: number
    nonRefundableWithdrawal: number
  }
  balance: {
    employeeBalance: number
    employerBalance: number
    vpfBalance: number
    totalBalance: number
  }
  audit: {
    createdAt: string
    sourceModule: string
  }
  isProvisionalRate: boolean
  rateApplied: number | null
  rateSourceFinYear: string | null
  dispute: CpfDisputeBadgeResponse | null
}

/** POST /api/v1/ess/cpf/disputes - attachmentS3Key/attachmentOriginalFilename come from a prior
 * POST /api/v1/documents/upload (category=CPF_DISPUTE_ATTACHMENT) call, never a raw file upload here. */
export interface CpfDisputeCreateRequest {
  cpfLedgerTransactionId: number
  disputeCategory: CpfDisputeCategory
  employeeRemarks: string
  attachmentS3Key: string | null
  attachmentOriginalFilename: string | null
}

/** Employee-facing dispute view - deliberately omits reviewer-internal fields (Part 40). */
export interface CpfDisputeResponse {
  id: number
  disputeNumber: string
  cpfLedgerTransactionId: number
  disputeCategory: CpfDisputeCategory
  status: CpfDisputeStatus
  employeeRemarks: string
  attachmentOriginalFilename: string | null
  raisedAt: string
  clarificationRequest: string | null
  employeeResponse: string | null
  resolutionRemarks: string | null
  resolvedAt: string | null
  rejectedAt: string | null
  withdrawnAt: string | null
  version: number
}

export interface CpfDisputeClarificationResponseRequest {
  response: string
}

/** One row of "My Disputes" or the admin dispute queue (Part 12). */
export interface CpfDisputeSummaryResponse {
  id: number
  disputeNumber: string
  employeeId: number
  employeeCode: string
  employeeName: string
  cpfLedgerTransactionId: number
  disputeCategory: CpfDisputeCategory
  status: CpfDisputeStatus
  raisedAt: string
  assignedToEmployeeId: number | null
}

/** Full reviewer-facing dispute view (Part 12) - includes reviewer-internal fields CpfDisputeResponse omits. */
export interface CpfDisputeAdminResponse {
  id: number
  disputeNumber: string
  employeeId: number
  employeeCode: string
  employeeName: string
  cpfLedgerTransactionId: number
  disputeCategory: CpfDisputeCategory
  status: CpfDisputeStatus
  employeeRemarks: string
  attachmentOriginalFilename: string | null
  attachmentS3Key: string | null
  raisedByEmployeeId: number
  raisedAt: string
  assignedToEmployeeId: number | null
  assignedAt: string | null
  reviewerRemarks: string | null
  clarificationRequest: string | null
  employeeResponse: string | null
  resolutionRemarks: string | null
  resolvedByEmployeeId: number | null
  resolvedAt: string | null
  rejectedByEmployeeId: number | null
  rejectedAt: string | null
  withdrawnAt: string | null
  version: number
}

export interface CpfDisputeAssignRequest {
  assigneeEmployeeId: number
  expectedVersion: number
}

export interface CpfDisputeStartReviewRequest {
  expectedVersion: number
}

/** POST .../resolve, .../reject, .../request-clarification - remarks required for all three. */
export interface CpfDisputeReviewActionRequest {
  remarks: string
  expectedVersion: number
}

/** One row of a dispute's status-change timeline (Part 41) - built off the existing generic audit_logs table. */
export interface CpfDisputeHistoryEntryResponse {
  action: string
  performedBy: string | null
  timestamp: string
  previousState: string | null
  newState: string | null
}

export type CpfInterimSettlementType = 'SUPERANNUATION' | 'RESIGNATION' | 'DEATH' | 'TRANSFER_OUT'

export interface CrystallizeInterimInterestRequest {
  employeeId: number
  settlementDate: string
  settlementType: CpfInterimSettlementType
}

// --- CPF Rate of Interest Entry (CpfStatutoryInterestRateController) - the notification master
// CpfRateResolutionService's Para 60(2) resolution reads from. ---
export interface CpfStatutoryInterestRateRequest {
  finYear: string
  baseCpfRate: number
  loanMarkupRate: number
  ministryOrderNo: string
  orderDate: string
}

/** effectiveLoanRate/effectiveFrom/effectiveTo are server-computed, never client-supplied - see CpfStatutoryInterestRateRequest. */
export interface CpfStatutoryInterestRateResponse {
  id: number
  finYear: string
  baseCpfRate: number
  loanMarkupRate: number
  effectiveLoanRate: number
  effectiveFrom: string
  effectiveTo: string
  ministryOrderNo: string
  orderDate: string
  isActive: boolean
  createdAt: string
  updatedAt: string
}

// --- CPF Trust Members' List (CpfTrustMemberController) - primary identifiers are cpfAcNo and uanNo. ---
export type CpfSettlementStatus = 'NOT_APPLICABLE' | 'PENDING' | 'IN_PROCESS' | 'OVERDUE' | 'SETTLED'

/** One row of the CPF Trust Members' List - GET /v1/payroll/trust/members. cpfBalance/totalPayable are
 * always server-computed (eeBalance+vpfBalance+erBalance, and +accruedInterest for the latter), never
 * independently entered - see CpfTrustMemberDirectoryService.toResponse(). settlementStatus/settlementDueDate/
 * settlementLagLabel/settlementLagDays are likewise always derived at read time (CpfSettlementCalculator),
 * never stored, so they move forward automatically with today's date. */
export interface CpfTrustMemberResponse {
  employeeId: number
  employeeCode: string
  fullName: string
  cpfAcNo: string
  uanNo: string | null
  status: string
  isSeparated: boolean
  separationDate: string | null

  eeBalance: number
  vpfBalance: number
  erBalance: number
  cpfBalance: number
  /** Current-FY interest not yet posted by an annual interest run - 0 once posted (already folded into the balances above), or if no statutory rate is notified for this FY yet. */
  accruedInterest: number
  totalPayable: number

  /** Raw TerminalSettlementStatus (DRAFT/AUDITED/APPROVED/DISBURSED), or null if no terminal settlement exists yet. */
  rawTerminalSettlementStatus: string | null
  settlementStatus: CpfSettlementStatus
  settlementDueDate: string | null
  settlementDate: string | null
  /** "Due in X days" / "Due today" / "X days overdue" / "Settled" / "-". */
  settlementLagLabel: string
  settlementLagDays: number | null
}

/** GET /v1/payroll/trust/members/summary - the KPI strip, always computed against the full membership (ignores the table's current search/filter). */
export interface CpfTrustMemberSummaryResponse {
  totalMembers: number
  activeAccounts: number
  separatedMembers: number
  pendingSettlement: number
  overdueSettlement: number
  uanMissing: number
  totalCpfBalance: number
}

export interface UpdateUanRequest {
  uanNo: string
}

export type CpfEpsEligibilityStatus = 'ELIGIBLE' | 'NOT_ELIGIBLE' | 'REVIEW_REQUIRED'

/** GET /v1/payroll/trust/members/{employeeId}/eps-eligibility - a placeholder-rule eligibility check, not a confirmed legal determination; see the backend service's own javadoc. */
export interface CpfEpsEligibilityResponse {
  employeeId: number
  fullName: string
  cpfAcNo: string
  uanNo: string | null
  dateOfBirth: string | null
  dateOfJoining: string | null
  dateOfSeparation: string | null
  epsMember: boolean
  eligibleServiceLabel: string
  eligibleServiceDays: number
  pensionableServiceLabel: string
  eligibility: CpfEpsEligibilityStatus
  eligibilityBasis: string
}

// --- CPF Trust: Loan/Withdrawal Origination (CpfLoanController) ---
export type CpfLoanType = 'REFUNDABLE_LOAN' | 'NON_REFUNDABLE_WITHDRAWAL'
export type CpfLoanApplicationStatus = 'APPLIED' | 'SANCTIONED' | 'DISBURSED' | 'CLOSED' | 'REJECTED'
/** cpf_loan_applications.recovery_phase - which of the two sequential payroll recovery phases a DISBURSED loan is in. */
export type CpfLoanRecoveryPhase = 'PRINCIPAL' | 'INTEREST' | 'CLOSED'
export const CPF_LOAN_PURPOSES = ['HOUSING', 'MEDICAL', 'MARRIAGE', 'EDUCATION', 'SPECIAL'] as const
export type CpfLoanPurpose = (typeof CPF_LOAN_PURPOSES)[number]
/** Derived server-side in CpfLoanApplicationResponse.from() - see CpfLoanRecoveryStatus's own javadoc for the calendar-months-elapsed-vs-recovered formula (loan-level health, not a month-by-month reconciliation). */
export type CpfLoanRecoveryStatus = 'NOT_APPLICABLE' | 'RECOVERED' | 'CURRENT' | 'DUE_THIS_MONTH' | 'OVERDUE'

export interface CpfLoanEligibilityResponse {
  employeeId: number
  runningEeBalance: number
  runningVpfBalance: number
  totalEligibleCorpus: number
  maxPermissibleAmount: number
  activeLoanExists: boolean
  outstandingActiveLoanBalance: number
  eligibilityReason: string
}

export interface CpfLoanApplicationRequest {
  employeeId: number
  loanType: CpfLoanType
  purpose: string
  appliedAmount: number
  totalInstallments: number
  reason?: string | null
}

export interface CpfLoanSanctionRequest {
  sanctionedAmount: number
  sanctionOrderNo: string
  sanctionDate: string
  totalInstallments: number
  /** Number of installments the total interest is spread over - separate from totalInstallments (the principal schedule), since Head 30 then Head 31 recovery runs sequentially, not in parallel. */
  interestInstallments: number
  /** Required (and must sum to sanctionedAmount) only for NON_REFUNDABLE_WITHDRAWAL - ignored for REFUNDABLE_LOAN, which always debits EE only. */
  sancNrwEe?: number | null
  sancNrwEr?: number | null
  sancNrwVpf?: number | null
}

export interface CpfLoanApplicationResponse {
  id: number
  loanApplicationNo: string
  employeeId: number
  employeeCode: string
  employeeName: string
  /** The CPF Trust's own principal account identifier - always the primary identifier in the UI, never employeeCode. Nullable until onboarding assigns one. */
  employeeCpfAcNo: string | null
  /** Supporting context only - never a standalone column/primary identifier. */
  employeeDepartmentName: string
  loanType: CpfLoanType
  purpose: string
  applicationReason: string | null
  appliedAmount: number
  sanctionedAmount: number
  sanctionOrderNo: string | null
  sanctionDate: string | null
  sancNrwEe: number
  sancNrwEr: number
  sancNrwVpf: number
  baseCpfRate: number
  interestRate: number
  totalInterestAmount: number
  monthlyRecoveryPrincipal: number
  monthlyRecoveryInterest: number
  totalInstallments: number
  recoveredInstallments: number
  totalInterestInstallments: number
  recoveredInterestInstallments: number
  outstandingBalance: number
  outstandingInterest: number
  recoveryPhase: CpfLoanRecoveryPhase
  isPreclosed: boolean
  preclosedAt: string | null
  status: CpfLoanApplicationStatus
  rejectionRemarks: string | null
  disbursedAt: string | null
  createdAt: string
  /** Part 7/38 - the cpf_application.id this loan was bridged from, when it originated through the rule-engine flow. Null for a loan applied directly through the legacy CpfLoanController. */
  cpfApplicationId: string | null
  recoveryStatus: CpfLoanRecoveryStatus
  /** The principal+interest amount expected this recovery cycle (whichever phase the loan is currently in) - 0 when recoveryStatus is NOT_APPLICABLE or RECOVERED. */
  currentCycleDue: number
}

/** GET /v1/payroll/trust/loans/{id}/projected-schedule - a projection of the loan's own REMAINING
 * installments (never posted, never a generic reducing-balance recalculation - see the backend DTO's own
 * javadoc for the exact rule and its one stated assumption). */
export interface CpfLoanProjectedInstallmentRow {
  installmentNo: number
  phase: 'PRINCIPAL' | 'INTEREST'
  amount: number
  balanceAfter: number
}

export interface CpfLoanProjectedScheduleResponse {
  available: boolean
  unavailableReason: string | null
  assumptionNote: string | null
  installments: CpfLoanProjectedInstallmentRow[]
}

/** GET /v1/payroll/trust/loans/{id}/recovery-history - merged payroll-batch-recovery + cash-settlement feed, newest first. */
export interface CpfLoanRecoveryHistoryEntryResponse {
  id: number
  source: 'PAYROLL_DEDUCTION' | 'CASH_SETTLEMENT'
  referenceNo: string
  actionType: string
  amount: number
  status: string
  postingDate: string
}

// --- CPF Loan Settlement (direct out-of-payroll cash/instrument settlement - CpfLoanController) ---
export type CpfLoanSettlementMode = 'CASH' | 'CHEQUE' | 'DEMAND_DRAFT' | 'NEFT' | 'RTGS' | 'OTHER'

/** GET /v1/payroll/trust/loans/{id}/settlement-quote - netPayoffAmount is what fully closes the loan today, factoring in the interest rebate for tenure not actually used. */
export interface CpfLoanSettlementQuoteResponse {
  loanId: number
  elapsedMonths: number
  outstandingBalance: number
  outstandingInterest: number
  originalProjectedInterest: number
  recomputedStatutoryInterest: number
  interestRebateAmount: number
  netPayoffAmount: number
}

export interface CpfLoanSettlementRequest {
  principalPaid: number
  interestPaid: number
  settlementType: CpfLoanSettlementMode
  instrumentOrChallanNo: string
  instrumentDate: string
  bankRealizationDate: string
  trustBankAccountCode: string
  challanDocRef?: string | null
  remarks?: string | null
}

export interface CpfLoanSettlementResponse {
  id: number
  receiptVoucherNo: string
  loanId: number
  loanApplicationNo: string
  employeeId: number
  employeeCode: string
  employeeName: string
  employeeCpfAcNo: string | null
  finYear: string
  settlementType: CpfLoanSettlementMode
  instrumentOrChallanNo: string
  instrumentDate: string
  bankRealizationDate: string
  trustBankAccountCode: string
  principalPaid: number
  interestPaid: number
  totalAmountPaid: number
  isEarlyForeclosure: boolean
  elapsedMonths: number
  originalProjectedInterest: number
  recomputedStatutoryInterest: number
  interestRebateAmount: number
  remarks: string | null
  createdAt: string
}

// --- CPF Trust: DB-driven rule-engine withdrawal/loan origination (CpfApplicationController) - apply ->
// sanction -> disburse, against whichever APPROVED, currently-effective rule version is configured for the
// chosen purpose. Deliberately separate from the legacy CpfLoanController flow above (cpf_application, not
// cpf_loan_applications) - a refundable purpose's successful disbursement bridges into exactly one linked
// CpfLoanApplication (see CpfLoanApplicationResponse.cpfApplicationId) so the existing repayment/recovery/
// settlement machinery activates for it automatically. ---

export interface CpfWithdrawalPurposeResponse {
  id: string
  code: string
  name: string
  description: string | null
  typeCode: string
  active: boolean
}

// CpfRuleDocumentConfig (documentName/mandatory/allowedMimeTypes/maxSizeKb) is already declared further
// below (the admin rule-config shape) - reused here for the eligibility response's own requiredDocuments
// list rather than redeclaring it, since a mandatory document's documentName must be echoed back verbatim
// in CpfApplicationDocumentSubmission.documentName for it to be recognized as satisfied.

/** Task 4 - one evaluated ceiling component (CeilingComponentResponse), structured sibling of calculationTrace. */
export interface CpfCeilingComponent {
  componentName: string
  sourceMetric: 'ELIGIBLE_BALANCE' | 'BASIC_PLUS_DA' | 'PROPERTY_COST' | 'OUTSTANDING_LOAN' | 'PAYROLL_DEDUCTION_CAPACITY' | 'FIXED_AMOUNT'
  calculatedValue: number
}

/** Task 4 - one head's configured debit priority + projected debit amount (HeadAllocationResponse). */
export interface CpfHeadAllocation {
  headCode: string
  headName: string
  debitPriority: number
  previewDebitAmount: number
}

/** Task 4 - non-mutating repayment preview (RepaymentPreviewResponse); principal-first, interest only
 * starts at interestPhaseStartInstallment (1-based). */
export interface CpfRepaymentPreview {
  tenureMonths: number
  principalAmount: number
  monthlyPrincipalInstallment: number
  principalInstallmentCount: number
  interestInstallmentCount: number
  interestPhaseStartInstallment: number
  monthlyInterestInstallment: number
  totalInterest: number
  totalRecovery: number
}

export interface CpfApplicationEligibilityResponse {
  purposeCode: string
  ruleVersionId: string
  ruleVersionTag: string
  eligible: boolean
  eligibilityReason: string
  totalEligibleBalance: number
  eligibleAmount: number
  serviceEligible: boolean
  serviceEligibilityReason: string
  frequencyEligible: boolean
  frequencyReason: string
  calculationTrace: string[]
  requiredDocuments: CpfRuleDocumentConfig[]
  ceilingComponents: CpfCeilingComponent[]
  headAllocation: CpfHeadAllocation[]
  repaymentPreview: CpfRepaymentPreview | null
  carriesRepaymentSchedule: boolean
  minTenureMonths: number | null
  maxTenureMonths: number | null
  defaultTenureMonths: number | null
}

/** A document the applicant actually submitted - documentName must match one of requiredDocuments' own names exactly; s3Key/originalFilename come from a prior POST /v1/documents/upload (category=CPF_WITHDRAWAL_SUPPORTING_DOC). */
export interface CpfApplicationDocumentSubmission {
  documentName: string
  s3Key: string
  originalFilename: string
}

export interface CpfApplicationRequest {
  employeeCode: string
  purposeCode: string
  appliedAmount: number
  basicPlusDa?: number | null
  propertyCost?: number | null
  payrollDeductionCapacity?: number | null
  submittedDocuments: CpfApplicationDocumentSubmission[]
  /** Feeds the OUTSTANDING_LOAN ceiling metric - only HOUSING_LOAN_REPAYMENT's rule reads this today. */
  outstandingLoan?: number | null
}

export type CpfApplicationStatus = 'APPLIED' | 'SANCTIONED' | 'DISBURSED' | 'REJECTED' | 'CLOSED'

export interface CpfApplicationResponse {
  id: string
  applicationNumber: string
  employeeCode: string
  purposeCode: string
  ruleVersionId: string
  ruleVersionTag: string
  status: CpfApplicationStatus
  appliedAmount: number
  eligibleAmount: number
  sanctionedAmount: number | null
  tenureMonths: number | null
  calculatedEmi: number | null
  calculationTrace: string
  submittedDocuments: string
  createdAt: string
  sanctionedAt: string | null
  disbursedAt: string | null
  /** The cpf_loan_applications.id this application's disbursement bridged into, when its purpose is refundable. Null for non-refundable withdrawals/final settlements. */
  linkedLoanId: number | null
}

export interface CpfApplicationSanctionRequest {
  sanctionedAmount: number
  tenureMonths?: number | null
  basicPlusDa?: number | null
  propertyCost?: number | null
  payrollDeductionCapacity?: number | null
  outstandingLoan?: number | null
}

// --- CPF Interest Management (CpfInterestRunController) - the admin-controlled Calculate -> Approve/Post
// -> Reverse -> Recalculate workflow for year-end ANNUAL_INTEREST. See CpfInterestRunService's own javadoc. ---
export type CpfInterestRunScope = 'ALL_MEMBERS' | 'SELECTED_MEMBER'
export type CpfInterestRunStatus = 'CALCULATED' | 'POSTED' | 'REVERSED' | 'FAILED'

/** One row of GET /interest/runs/years - the FY dashboard (Part 6/39 of the module spec). */
export interface CpfInterestFinancialYearStatusResponse {
  finYear: string
  configuredRate: number | null
  calculationBasisAvailable: boolean
  fullYearDataAvailable: boolean
  activeRunId: number | null
  status: CpfInterestRunStatus | null
  postingAllowed: boolean
  dependencyBlockedReason: string | null
  membersProcessed: number
  totalInterestPosted: number
  postedByEmployeeId: number | null
  postedAt: string | null
}

export interface CpfInterestCalculateRequest {
  finYear: string
  scope: CpfInterestRunScope
  employeeId: number | null
  interestOrderNo: string
  interestOrderDate: string
}

export interface CpfInterestMemberBreakdown {
  employeeId: number
  employeeCode: string
  employeeName: string
  openingBalance: number
  totalContributions: number
  totalWithdrawals: number
  eeInterest: number
  erInterest: number
  vpfInterest: number
  totalInterest: number
  projectedClosingBalance: number
  dataReviewRequired: boolean
  dataReviewReason: string | null
  legacyAnomalyWarning: boolean
  legacyAnomalyMessage: string | null
}

export interface CpfInterestCalculationPreviewResponse {
  runId: number
  finYear: string
  scope: CpfInterestRunScope
  interestRate: number
  memberCount: number
  totalOpeningBalance: number
  totalContributions: number
  totalWithdrawals: number
  totalEeInterest: number
  totalErInterest: number
  totalVpfInterest: number
  totalStatutoryInterest: number
  dataReviewRequired: boolean
  members: CpfInterestMemberBreakdown[]
}

export interface CpfAnnualInterestRunResponse {
  id: number
  finYear: string
  scope: CpfInterestRunScope
  memberEmployeeId: number | null
  declaredInterestRate: number
  interestOrderNo: string
  interestOrderDate: string
  runDate: string
  totalMembersProcessed: number
  totalInterestCreditedEe: number
  totalInterestCreditedEr: number
  totalInterestCreditedVpf: number
  status: CpfInterestRunStatus
  dataReviewRequired: boolean
  calculatedByEmployeeId: number | null
  calculatedAt: string | null
  postedByEmployeeId: number | null
  postedAt: string | null
  reversedByEmployeeId: number | null
  reversedAt: string | null
  remarks: string | null
}

// --- CPF Trust Loan & Advances rule engine (CpfWithdrawalRuleController/CpfApplicationController) - the
// DRAFT -> PENDING_VERIFICATION -> PENDING_APPROVAL -> APPROVED workflow driving withdrawal eligibility/
// ceiling calculation. Ids are UUID strings (this schema predates this app's usual Long/BIGSERIAL
// convention - see CpfHeadMaster's own backend javadoc). ---
export type CpfRuleStatus = 'DRAFT' | 'PENDING_VERIFICATION' | 'PENDING_APPROVAL' | 'APPROVED' | 'REJECTED' | 'SUPERSEDED' | 'EXPIRED' | 'REQUIRES_CONFIRMATION'
export type CpfFrequencyScope = 'SERVICE' | 'FINANCIAL_YEAR' | 'CALENDAR_YEAR' | 'ROLLING_PERIOD' | 'NONE'
export type CpfRepaymentCreditMethod = 'ORIGINAL_DEBIT_HEAD' | 'CONFIGURED_PRIORITY' | 'PROPORTIONAL' | 'SPECIFIC_HEAD' | 'OTHER_TRUST_RULE'
export type CpfCeilingSourceMetric = 'ELIGIBLE_BALANCE' | 'BASIC_PLUS_DA' | 'PROPERTY_COST' | 'OUTSTANDING_LOAN' | 'PAYROLL_DEDUCTION_CAPACITY' | 'FIXED_AMOUNT'
export type CpfCeilingOperator = 'MULTIPLY' | 'PERCENTAGE' | 'FIXED'

export interface CpfWithdrawalTypeResponse {
  id: string
  code: string
  name: string
  refundable: boolean
  settlement: boolean
  active: boolean
}

export interface CpfWithdrawalPurposeResponse {
  id: string
  code: string
  name: string
  description: string | null
  typeCode: string
  active: boolean
}

export interface CpfHeadMasterResponse {
  id: string
  code: string
  name: string
  classification: string
  interestBearing: boolean
  withdrawalAllowed: boolean
  active: boolean
}

export interface CpfRuleHeadConfig {
  headCode: string
  eligible: boolean
  debitPriority: number
  recreditPriority: number
}

export interface CpfRuleCeilingConfig {
  componentName: string
  sourceMetric: CpfCeilingSourceMetric
  operator: CpfCeilingOperator
  factorValue: number
  displayOrder: number
}

export interface CpfRuleDocumentConfig {
  documentName: string
  mandatory: boolean
  allowedMimeTypes?: string | null
  maxSizeKb?: number | null
}

export interface CpfWithdrawalRuleVersionRequest {
  purposeCode: string
  versionTag: string
  effectiveFrom: string
  changeReason: string
  minServiceMonths: number
  includePreviousService: boolean
  allowBreakInService: boolean
  frequencyScope: CpfFrequencyScope
  maxOccurrences: number
  maxActiveConcurrency: number
  balanceRetentionPct: number | null
  repaymentCreditMethod: CpfRepaymentCreditMethod
  minTenureMonths: number | null
  maxTenureMonths: number | null
  defaultTenureMonths: number | null
  interestRateAnnual: number | null
  interestMethod: string | null
  allowPrepayment: boolean | null
  allowConversion: boolean | null
  payrollCapType: string | null
  taxRuleReference: string | null
  taxServiceThresholdMonths: number | null
  workflowDefinitionCode: string | null
  heads: CpfRuleHeadConfig[]
  ceilings: CpfRuleCeilingConfig[]
  documents: CpfRuleDocumentConfig[]
}

export interface CpfWithdrawalRuleVersionResponse {
  id: string
  purposeCode: string
  versionTag: string
  status: CpfRuleStatus
  effectiveFrom: string
  effectiveTo: string | null
  approvalReference: string | null
  changeReason: string
  createdBy: string
  verifiedBy: string | null
  approvedBy: string | null
  approvedAt: string | null
  minServiceMonths: number
  includePreviousService: boolean
  allowBreakInService: boolean
  frequencyScope: CpfFrequencyScope
  maxOccurrences: number
  maxActiveConcurrency: number
  balanceRetentionPct: number
  repaymentCreditMethod: CpfRepaymentCreditMethod
  minTenureMonths: number | null
  maxTenureMonths: number | null
  defaultTenureMonths: number | null
  interestRateAnnual: number | null
  interestMethod: string | null
  payrollCapType: string
  taxRuleReference: string | null
  taxServiceThresholdMonths: number | null
  workflowDefinitionCode: string
}

export interface CpfRuleSimulatorRequest {
  purposeCode: string
  ruleVersionId?: string | null
  employeeCode?: string | null
  headABalance?: number | null
  headBBalance?: number | null
  headCBalance?: number | null
  basicPlusDa?: number | null
  propertyCost?: number | null
  existingPayrollDeductions?: number | null
  requestedAmount?: number | null
  loanTenureMonths?: number | null
}

export interface CpfRuleSimulatorResponse {
  ruleVersionId: string
  ruleVersionTag: string
  ruleStatus: string
  serviceEligible: boolean
  serviceEligibilityReason: string
  frequencyEligible: boolean
  frequencyReason: string
  totalEligibleBalance: number
  finalEligibleAmount: number
  debitAllocationByHead: Record<string, number>
  projectedEmi: number | null
  taxLikely: boolean
  calculationTrace: string[]
}

export interface CpfApplicationEligibilityResponse {
  purposeCode: string
  ruleVersionId: string
  ruleVersionTag: string
  eligible: boolean
  eligibilityReason: string
  totalEligibleBalance: number
  eligibleAmount: number
  serviceEligible: boolean
  serviceEligibilityReason: string
  frequencyEligible: boolean
  frequencyReason: string
  calculationTrace: string[]
}

export interface CpfApplicationResponse {
  id: string
  applicationNumber: string
  employeeCode: string
  purposeCode: string
  ruleVersionId: string
  ruleVersionTag: string
  status: 'APPLIED' | 'SANCTIONED' | 'DISBURSED' | 'REJECTED' | 'CLOSED'
  appliedAmount: number
  eligibleAmount: number
  sanctionedAmount: number | null
  tenureMonths: number | null
  calculatedEmi: number | null
  calculationTrace: string
  createdAt: string
  sanctionedAt: string | null
  disbursedAt: string | null
}

// ---------------------------------------------------------------------------
// JCIECCS (JCI Employees' Co-Operative Credit Society) - backend controllers:
// JciEccsMemberController, JciEccsLoanController, JciEccsPayrollBatchController,
// JciEccsMigrationController. Field names/enums mirror the backend DTOs exactly.
// ---------------------------------------------------------------------------

export type JciEccsLoanProductCode = 'TERM' | 'EMERGENCY'
export type JciEccsMembershipStatus = 'ACTIVE' | 'SUSPENDED' | 'CLOSED'
export type JciEccsLoanStatus = 'PENDING' | 'ACTIVE' | 'RESTRUCTURED' | 'CLOSED' | 'DEFAULTED' | 'WRITTEN_OFF'
export type JciEccsScheduleStatus = 'FUTURE' | 'DUE' | 'PARTIAL' | 'PAID' | 'OVERDUE' | 'RESTRUCTURED' | 'WAIVED'
export type JciEccsDebitStatus = 'PENDING_DEBIT' | 'DEBIT_SUCCESS' | 'DEBIT_PARTIAL' | 'DEBIT_FAILED' | 'REVERSED'
export type JciEccsCollectionBatchStatus = 'LOCKED' | 'PROCESSED' | 'REOPENED'

export interface JciEccsMemberResponse {
  id: number
  employeeId: number
  employeeCode: string | null
  memberName: string | null
  placeOfPosting: string | null
  membershipCode: string
  membershipDate: string
  membershipStatus: JciEccsMembershipStatus
  shareBalance: number
  fundBalance: number
  securityBalance: number
  thriftMonthlyAmount: number
}

/** PUT /api/jcieccs/members/{id}/status - remarks required server-side for SUSPENDED/CLOSED (Bye-laws 15/16). */
export interface JciEccsMemberStatusChangeRequest {
  status: JciEccsMembershipStatus
  effectiveDate: string
  remarks?: string | null
}

export interface JciEccsLoanResponse {
  id: number
  loanIssueId: string
  memberId: number
  productCode: string
  sanctionDate: string
  disbursementDate: string
  disbursementCycleCode: string
  sanctionedAmount: number
  disbursedAmount: number
  tenureMonths: number
  annualInterestRate: number
  monthlyPrincipalInstallment: number
  outstandingPrincipal: number
  status: JciEccsLoanStatus
  parentLoanId: number | null
  restructuringCount: number
  topupCount: number
}

export interface JciEccsLoanScheduleResponse {
  id: number
  installmentNo: number
  cycleCode: string
  openingPrincipal: number
  principalDue: number
  interestDue: number
  totalDue: number | null
  principalPaid: number
  interestPaid: number
  totalPaid: number | null
  principalOutstanding: number
  status: JciEccsScheduleStatus
}

export interface JciEccsLoanCreateRequest {
  employeeCode: string
  productCode: JciEccsLoanProductCode
  sanctionedAmount: number
  tenureMonths?: number | null
  applicationDate: string
  sanctionDate: string
  disbursementDate: string
}

export interface JciEccsRestructureRequest {
  tenureMonths: number
  effectiveDate: string
}

export interface JciEccsTopUpRequest {
  topUpAmount: number
  tenureMonths: number
  effectiveDate: string
}

// --- JCIECCS employee self-service request/approval queue (merged Loans & Advances dashboard, section 5) -
// JciEccsLoanRequestController. A request never mutates jcieccs_loan itself; approval drives the existing
// createLoan/restructure/topUp and stamps resultingLoanId back onto the row. ---

export type JciEccsLoanRequestType = 'NEW_LOAN' | 'RESTRUCTURE' | 'TOPUP'
export type JciEccsLoanRequestStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'WITHDRAWN'

export interface JciEccsLoanRequestResponse {
  id: number
  requestNo: string
  employeeId: number
  employeeCode: string | null
  employeeName: string | null
  requestType: JciEccsLoanRequestType
  productCode: string | null
  targetLoanId: number | null
  targetLoanIssueId: string | null
  requestedAmount: number | null
  requestedTenureMonths: number | null
  reason: string | null
  status: JciEccsLoanRequestStatus
  resultingLoanId: number | null
  resultingLoanIssueId: string | null
  submittedByEmployeeId: number
  submittedAt: string
  reviewedByEmployeeId: number | null
  reviewedAt: string | null
  reviewRemarks: string | null
  effectiveDate: string | null
  version: number
}

export interface JciEccsNewLoanRequestSubmission {
  productCode: JciEccsLoanProductCode
  requestedAmount: number
  requestedTenureMonths?: number | null
  reason?: string | null
}

export interface JciEccsRestructureRequestSubmission {
  loanId: number
  requestedTenureMonths: number
  reason?: string | null
}

export interface JciEccsTopUpRequestSubmission {
  loanId: number
  topUpAmount: number
  requestedTenureMonths: number
  reason?: string | null
}

export interface JciEccsLoanRequestApprovalRequest {
  effectiveDate: string
  remarks?: string | null
  expectedVersion?: number | null
}

export interface JciEccsLoanInstallmentPreviewResponse {
  installmentNo: number
  openingPrincipal: number
  principalDue: number
  interestDue: number
  closingPrincipal: number
}

export interface JciEccsLoanPreviewResponse {
  eligible: boolean
  ineligibilityReason: string | null
  principal: number | null
  tenureMonths: number
  annualInterestRate: number | null
  standardInstallment: number
  firstInstallmentInterest: number | null
  totalInterest: number | null
  totalRecovery: number | null
  existingOutstanding: number | null
  installments: JciEccsLoanInstallmentPreviewResponse[]
}

export interface JciEccsLoanProductEmployeeViewResponse {
  productCode: string
  productName: string
  maxAmount: number
  maxTenureMonths: number
  topupAllowed: boolean
  topupMinRepaidPct: number | null
  annualInterestRate: number
}

export interface JciEccsCashRepaymentRequest {
  principalAmount: number
  interestAmount: number
  repaymentDate: string
  referenceId?: string | null
  idempotencyKey: string
}

export interface JciEccsCollectionDetailResponse {
  id: number
  employeeId: number
  memberId: number
  employeeCode: string | null
  employeeName: string | null
  thriftAmount: number
  termLoanId: number | null
  termPrincipal: number
  termInterest: number
  emergencyLoanId: number | null
  emergencyPrincipal: number
  emergencyInterest: number
  totalSnapshotAmount: number | null
  debitStatus: JciEccsDebitStatus
  actualDebitedAmount: number
}

export interface JciEccsMonthlyDemandPreviewResponse {
  salaryYear: number
  salaryMonth: number
  cycleCode: string
  alreadySubmitted: boolean
  totalExpectedAmount: number
  details: JciEccsCollectionDetailResponse[]
}

export type JciEccsMonthlyDemandStatus = 'QUEUED' | 'INCLUDED_IN_PAYROLL_BATCH' | 'SALARY_DISBURSED'
export interface JciEccsMonthlyDemandListResponse {
  id: number
  salaryYear: number
  salaryMonth: number
  cycleCode: string
  totalExpectedAmount: number
  submittedAt: string
  financialYear: string
  initiatedByCode: string | null
  initiatedByName: string | null
  status: JciEccsMonthlyDemandStatus
  statusDescription: string
  payrollBatchId: number | null
  payrollBatchNo: string | null
  withdrawAllowed: boolean
}

export interface JciEccsCollectionBatchResponse {
  id: number
  payrollRunId: string
  cycleCode: string
  batchStatus: JciEccsCollectionBatchStatus
  lockedAt: string
  debitConfirmedAt: string | null
  totalExpectedAmount: number
  totalDebitedAmount: number
  details: JciEccsCollectionDetailResponse[]
}

export interface JciEccsFinancialPositionResponse {
  member: JciEccsMemberResponse
  activeTermLoan: JciEccsLoanResponse | null
  activeEmergencyLoan: JciEccsLoanResponse | null
}

// --- JCIECCS Lifecycle Engine Phase 2: three-way reconciliation (DEMAND vs ACTUAL RECOVERY vs LEDGER
// POSTING) + admin integrity checks. Never trust the frontend to compute these - always server-derived. ---

export type JciEccsRecoveryComponent = 'THRIFT' | 'TERM_INTEREST' | 'TERM_PRINCIPAL' | 'EMERGENCY_INTEREST' | 'EMERGENCY_PRINCIPAL'
export type JciEccsRecoverySource = 'PAYROLL' | 'CASH' | 'REVERSAL'
export type JciEccsRecoveryStatus = 'PENDING' | 'CONFIRMED' | 'PARTIAL' | 'FAILED' | 'POSTED' | 'REVERSED' | 'RECONCILIATION_REQUIRED'
export type JciEccsReconciliationStatus =
  | 'MATCHED'
  | 'PARTIAL'
  | 'NOT_RECOVERED'
  | 'OVER_RECOVERED'
  | 'POSTING_PENDING'
  | 'POSTING_MISMATCH'
  | 'REVERSED'
  | 'LOCKED_SNAPSHOT_CONFLICT'
  | 'ERROR'
export type JciEccsReconciliationReasonCode =
  | 'PARTIAL_PAYROLL_DEBIT'
  | 'FAILED_PAYROLL_DEBIT'
  | 'OVER_DEBIT'
  | 'POSTING_MISMATCH'
  | 'DUPLICATE_CONFIRMATION'
  | 'CASH_RECOVERY_AFTER_SNAPSHOT_LOCK'
  | 'REVERSAL_AFTER_PAYROLL_POSTING'
  | 'LOAN_BALANCE_MISMATCH'
  | 'SCHEDULE_RECOVERY_MISMATCH'
  | 'UNKNOWN'
export type JciEccsReconciliationResolutionAction =
  | 'ACKNOWLEDGE'
  | 'MARK_RESOLVED'
  | 'REQUEST_PAYROLL_CORRECTION'
  | 'REVERSE_RECOVERY'
  | 'NO_ACTION_REQUIRED'

export interface JciEccsReconciliationResponse {
  id: number
  payrollRunId: string | null
  collectionDetailId: number | null
  membershipCode: string
  memberName: string | null
  employeeId: number
  loanId: number | null
  loanIssueId: string | null
  component: JciEccsRecoveryComponent | null
  expectedAmount: number
  actualAmount: number
  postedAmount: number
  varianceAmount: number
  status: JciEccsReconciliationStatus
  reasonCode: JciEccsReconciliationReasonCode
  detectedAt: string
  resolved: boolean
  resolvedAt: string | null
  resolvedBy: number | null
  resolutionAction: JciEccsReconciliationResolutionAction | null
  resolutionRemarks: string | null
}

export interface JciEccsReconciliationSummaryResponse {
  payrollRunId: string
  totalLines: number
  countsByStatus: Partial<Record<JciEccsReconciliationStatus, number>>
}

export interface JciEccsResolveReconciliationRequest {
  action: JciEccsReconciliationResolutionAction
  remarks: string
}

export interface JciEccsLoanReconciliationResponse {
  loanId: number
  originalPrincipal: number
  postedPrincipalRecovery: number
  postedPrincipalReversals: number
  derivedOutstanding: number
  storedOutstanding: number
  outstandingVariance: number
  schedulePrincipalRecovered: number
  ledgerPrincipalRecovered: number
  scheduleInterestRecovered: number
  ledgerInterestRecovered: number
  status: JciEccsReconciliationStatus
}

export type JciEccsIntegrityCheckSeverity = 'INFO' | 'WARNING' | 'CRITICAL'

export interface JciEccsIntegrityCheckResultResponse {
  checkType: string
  entityType: string
  entityId: number
  severity: JciEccsIntegrityCheckSeverity
  message: string
  expectedValue: string
  actualValue: string
  detectedAt: string
}

/** The priority-cascade recovery/allocation audit trail (spec section 66). */
export interface JciEccsRecoveryAllocationLine {
  sequence: number
  component: JciEccsRecoveryComponent
  expectedAmount: number
  allocatedAmount: number
  loanId: number | null
  loanScheduleId: number | null
}

export interface JciEccsRecoveryResponse {
  id: number
  source: JciEccsRecoverySource
  status: JciEccsRecoveryStatus
  membershipCode: string
  employeeId: number
  loanId: number | null
  loanIssueId: string | null
  grossAmount: number
  createdAt: string
  postedAt: string | null
  reversalOfRecoveryId: number | null
  allocations: JciEccsRecoveryAllocationLine[]
}

// --- JCIECCS Lifecycle Engine Phase 3: no-dues / settlement position, integrated with the existing HR
// exit-clearance workflow (never a duplicate separation engine). ---

export interface JciEccsSettlementResponse {
  id: number
  membershipCode: string
  employeeId: number
  exitClearanceRequestId: number | null
  exitClearanceItemStatus: string | null
  separationType: string | null
  separationDate: string | null
  shareBalance: number
  fundBalance: number
  securityBalance: number
  thriftBalance: number
  termPrincipalOutstanding: number
  termInterestOutstanding: number
  emergencyPrincipalOutstanding: number
  emergencyInterestOutstanding: number
  otherDues: number
  setoffAmount: number
  netLiability: number
  stale: boolean
  calculatedAt: string
  remarks: string | null
}

export interface JciEccsClearNoDuesRequest {
  remarks: string
}

export interface JciEccsStagingMemberRequest {
  employeeCode: string
  membershipCode: string
  membershipDate: string
  shareBalance?: number | null
  fundBalance?: number | null
  securityBalance?: number | null
  thriftMonthlyAmount?: number | null
}

export interface JciEccsMigrationStatusResponse {
  pending: number
  promoted: number
  rejected: number
  rejectedRows: { id: number; employeeCode: string; membershipCode: string; rejectionReason: string | null }[]
}

export interface JciEccsLegacyLoanImportResponse {
  importedLoans: number
  skippedExistingLoans: number
  importedRepayments: number
  warnings: string[]
}

// --- Leave Sanction / Forwarding Workbench + Link Officer (LeaveWorkbenchController, /v1/leave-workbench) ---
export interface WorkbenchLinkOfficerView {
  required: boolean
  state: 'NOT_REQUIRED' | 'MISSING' | 'ACTIVE' | 'REVALIDATION_REQUIRED'
  employeeId: number | null
  name: string | null
  acknowledged: boolean
  blockedReason: string | null
}
export interface WorkbenchInboxItem {
  id: number
  applicationNumber: string
  applicationType: 'LEAVE' | 'STATION_LEAVE'
  applicantId: number
  applicantCode: string
  applicantName: string
  applicantDesignation: string | null
  applicantPost: string | null
  department: string | null
  office: string | null
  leaveTypeCode: string
  leaveTypeName: string
  startDate: string
  endDate: string
  totalDays: number
  workflowStage: string
  submittedAt: string
  currentAuthority: WorkbenchRouteAuthority | null
  nextAuthority: WorkbenchRouteAuthority | null
  routeSequence: number
  totalRouteSteps: number
  frozenRoute: WorkbenchRouteAuthority[]
  canForward: boolean
  canSanction: boolean
  canReject: boolean
  linkOfficer: WorkbenchLinkOfficerView
  reason: string | null
  stationAddress: string | null
  stationContact: string | null
  linkedLeaveApplicationId: number | null
}
export interface WorkbenchRouteAuthority { sequence: number; name: string; designation: string | null; post: string | null; stepType: string; status: string }
export interface WorkbenchInboxCounts {
  pending: number
  byStage: Record<string, number>
  linkOfficerMissing: number
  linkOfficerRevalidationRequired: number
}
export interface WorkbenchOutboxItem { actionId: number; applicationId: number; applicationNumber: string; applicationType: 'LEAVE' | 'STATION_LEAVE'; applicantCode: string; applicantName: string; leaveTypeCode: string; startDate: string; endDate: string; totalDays: number; action: 'RECOMMEND_FORWARD' | 'SANCTION' | 'REJECT'; forwardedToName: string | null; remarks: string | null; actionedAt: string }
export interface LinkOfficerCandidate {
  employeeId: number
  employeeCode: string
  name: string
  designation: string | null
  post: string | null
  departmentName: string | null
  officeName: string | null
  eligible: boolean
  availability: 'AVAILABLE' | 'CAUTION' | 'UNAVAILABLE'
  blockers: string[]
  warnings: string[]
  leaveConflicts: { applicationId: number; status: string; leaveType: string; from: string; to: string }[]
  overlappingLinkOfficerAssignments: { assignmentId: number; leaveApplicationId: number; from: string; to: string }[]
}
export interface LinkOfficerAssignment {
  id: number
  leaveApplicationId: number
  linkOfficerEmployeeId: number
  linkOfficerName: string
  selectedByEmployeeId: number
  effectiveFrom: string
  effectiveTo: string
  status: 'ACTIVE' | 'REVALIDATION_REQUIRED' | 'SUPERSEDED' | 'CANCELLED'
  intimationStatus: 'PENDING' | 'SENT' | 'FAILED' | 'NO_ADDRESS'
  intimatedAt: string | null
  acknowledgedAt: string | null
  conflictSummary: string | null
  supersedesId: number | null
  supersededById: number | null
  endReason: string | null
}
export interface LinkOfficerHistory {
  assignments: LinkOfficerAssignment[]
  events: { assignmentId: number; eventType: string; actorEmployeeId: number | null; detail: string | null; at: string }[]
}

// --- Leave financial processing (arrear revisions + supplementary disbursement) ---
export interface LeaveFinancialRevisionResponse {
  id: number
  sourceType: 'IN_SERVICE_EL_ENCASHMENT' | 'TERMINAL_LEAVE_ENCASHMENT'
  sourceId: number
  payeeEmployeeId: number
  arrearType: string
  revisionRef: string
  originalEntitlement: number
  priorArrears: number
  revisedCumulativeEntitlement: number
  arrearAmount: number
  status: string
  financialEventId: number | null
  payeeName: string
  payeeEmploymentStatus: string
  payeeDetailsVerified: boolean
}
export interface SupplementaryDisbursementResponse {
  id: number
  sourceType: string
  sourceId: number
  payeeEmployeeId: number
  employmentStatusSnapshot: string
  amount: number
  status: 'PENDING_AUTHORIZATION' | 'AUTHORIZED' | 'PAID' | 'FAILED' | 'REVERSED' | 'CANCELLED'
  paymentReference: string | null
  attempts: number
  sourceReference: string | null
  payeeVerified: boolean
  makerEmployeeId: number
  authorizerEmployeeId: number | null
  payeeName: string
}
export interface TerminalLeaveCertificateView {
  id: number
  status: 'VERIFIED' | 'CONSUMED' | 'REVOKED'
  verifierEmployeeId: number
  verifierDesignation: string | null
  competentVerifierRule: string
  boundaryLedgerEntryId: number | null
  verifiedElDays: number
  verifiedHplDays: number
}

// --- Late-attendance CL penalty condonation / administrative correction (LatePenaltyController) ---
export type LatePenaltyStatus = 'NO_REQUEST' | 'PENDING' | 'APPROVED' | 'REJECTED'
export interface LatePenaltyRow {
  penaltyLedgerEntryId: number
  dailyAttendanceId: number | null
  employeeId: number
  employeeCode: string
  employeeName: string
  attendanceDate: string
  leaveTypeCode: string
  penaltyDays: number
  penaltyDescription: string
  /** The penalty fell to Leave Without Pay: it affects salary and is a payroll correction, never a leave-ledger reversal. */
  requiresPayrollCorrection: boolean
  requestId: number | null
  requestType: 'CONDONATION' | 'ADMIN_CORRECTION' | null
  status: LatePenaltyStatus
  reason: string | null
  requestedById: number | null
  requestedByName: string | null
  requestedAt: string | null
  windowDeadline: string | null
  windowOpen: boolean
  decidedByName: string | null
  decidedAt: string | null
  decisionRemarks: string | null
  reversalLedgerEntryId: number | null
  reversalDays: number | null
  balanceBefore: number | null
  balanceAfter: number | null
  canRequest: boolean
  canDecide: boolean
  canReverse: boolean
  /** Monthly governance status of this penalty (null when it is not (yet) a case of a monthly cycle). */
  monthlyStatus: string | null
  monthlyAuthority: string | null
  monthlyDecisionRemark: string | null
  monthlyPeriod: string | null
}

// --- Monthly late-attendance condonation governance (LateCondonationController) ---
export type LateCondonationCycleStatus = 'OPEN' | 'SUBMITTED_TO_HR_ADMIN' | 'RETURNED_TO_MAKER' | 'READY_FOR_AUTHORITY' | 'FORWARDED_TO_AUTHORITIES' | 'PARTIALLY_DECIDED' | 'DECISION_COMPLETE' | 'CONDONATION_POSTED' | 'CLOSED'
export type LateCondonationCaseStatus = 'PREPARED' | 'PENDING_DECISION' | 'APPROVED_FOR_CONDONATION' | 'PENALTY_RETAINED' | 'RETURNED_FOR_CLARIFICATION' | 'CLARIFICATION_PROVIDED' | 'POSTED' | 'NOT_POSTED_ALREADY_REVERSED'
export interface LateCondonationCycleView {
  id: number
  payrollLabel: string
  payrollYear: number
  payrollMonth: number
  periodStart: string
  periodEnd: string
  /** Built by the backend from the Payroll engine (26th previous month - 25th); never derived in the browser. */
  periodLabel: string
  status: LateCondonationCycleStatus
  returnReason: string | null
  openedBy: string | null
  submittedBy: string | null
  reviewedBy: string | null
  compiledAt: string | null
  postedAt: string | null
  closedAt: string | null
  /** What THIS caller may do NOW (cycle state + DB-backed permission + maker/checker) - the client only renders it. */
  actions: string[]
  cases: number
  employees: number
}
export interface LateCondonationGroupRow { key: string; cases: number; approved: number; retained: number; returned: number; pending: number }
export interface LateCondonationSummary {
  totalRecords: number; employeesAffected: number; authorityBatches: number; authorityBatchesCompleted: number; authorityBatchesPending: number
  prepared: number; pendingDecision: number; approvedForCondonation: number; penaltyRetained: number; returnedForClarification: number; posted: number; notPostedAlreadyReversed: number
  grossDeductionDays: number; approvedDays: number; restoredDays: number; payrollBlockingPolicyIntroduced: boolean
  byAuthority: LateCondonationGroupRow[]; byDepartment: LateCondonationGroupRow[]; byRegion: LateCondonationGroupRow[]
}
export interface LateCondonationRecordRow {
  recordId: number; employeeCode: string; employeeName: string; designation: string | null; department: string | null; posting: string | null; region: string | null
  attendanceDate: string; lateInstance: number; leaveHead: string; penaltyDays: number; penaltyLedgerRef: number; preparationRemarks: string | null; preparationFlagged: boolean
  status: LateCondonationCaseStatus; authority: string | null; authorityType: string | null; decisionRemark: string | null; decidedBy: string | null; decidedAt: string | null
  clarificationResponse: string | null; reversalLedgerRef: number | null; requiresPayrollCorrection: boolean
}
export interface LateCondonationRoutePreview {
  recordId: number; employeeCode: string; employeeName: string; department: string | null; posting: string | null; authorityType: string | null; authorityCode: string | null
  authorityName: string | null; authorityRole: string | null; rule: string | null; scope: string | null; errorCode: string | null; error: string | null
}
export interface LateCondonationPostResult { cycleId: number; posted: number; notPostedAlreadyReversed: number; retained: number; alreadyPosted: boolean }
export interface LateCondonationRegister {
  organisation: string; title: string; periodLabel: string; generatedAt: string; cycleStatus: string; summary: LateCondonationSummary; rows: Record<string, string | number | null>[]
}
export interface LateCondonationBatchSummary {
  batchId: number; payrollLabel: string; periodStart: string; periodEnd: string; cycleStatus: LateCondonationCycleStatus; authorityType: string; scope: string | null; routingRule: string
  total: number; decided: number; outstanding: number; approved: number; retained: number; returned: number; forwardedAt: string
}
export interface LateCondonationCase {
  recordId: number; employeeCode: string; employeeName: string; designation: string | null; department: string | null; posting: string | null; region: string | null; attendanceDate: string
  lateInstance: number; leaveHead: string; penaltyDays: number; penaltyLedgerRef: number; preparationRemarks: string | null; preparationFlagged: boolean; status: LateCondonationCaseStatus
  decisionRemark: string | null; clarificationResponse: string | null; selfCase: boolean; canDecide: boolean
}
export interface LateCondonationEmployeeGroup { employeeCode: string; employeeName: string; designation: string | null; department: string | null; posting: string | null; region: string | null; cases: LateCondonationCase[] }
export interface LateCondonationBatchDetail { summary: LateCondonationBatchSummary; authorityName: string; authorityDesignation: string | null; employees: LateCondonationEmployeeGroup[] }
export interface LateCondonationHistoryItem { date: string; kind: string; head: string | null; days: number | null; status: string | null; detail: string | null }

// --- Payroll attendance period finalisation (AttendancePeriodController) ---
export interface AttendancePeriodStatus {
  period: { cycleYear: number; cycleMonth: number; start: string; end: string }
  finalised: boolean
  version: number | null
  finalisationId: number | null
  finalisedAt: string | null
  payrollConsumed: boolean
  openCorrections: number
  reopenPending: boolean
  supersededVersions: number
  pendingReopenRequestId: number | null
}
export interface AttendancePeriodException { employeeCode: string; date: string; code: string; detail: string | null }
export interface AttendancePeriodAssessment { period: AttendancePeriodStatus['period']; employees: number; days: number; exceptions: AttendancePeriodException[]; ready: boolean }
export interface AttendancePeriodTotals { employeeCode: string; payableDays: number; unpaidDays: number; halfPayDays: number; paidAbsenceDays: number; days: number }
export interface AttendancePeriodCorrection {
  employeeCode: string; attendanceDate: string; reasons: string; status: string
  snapshotPayable: number; snapshotUnpaid: number; snapshotHalfPay: number
  currentPayable: number | null; currentUnpaid: number | null; currentHalfPay: number | null; payrollConsumed: boolean
}

// --- Gate B: controlled Leave policy Rules & Configuration (LeavePolicyGovernanceController, /leave-policy-governance) ---
export type PolicyCategory = 'GOVERNED_CONFIGURATION' | 'CODE_INVARIANT' | 'MASTER_DATA' | 'DERIVED' | 'EXTERNAL_INTEGRATION'
export type PolicyDisposition = 'CONFIGURABLE_NOW' | 'READ_ONLY_POLICY_VALUE' | 'CODE_INVARIANT' | 'MASTER_DATA' | 'DERIVED' | 'EXTERNAL_INTEGRATION'
export interface PolicyCatalogEntry {
  key: string; name: string; category: PolicyCategory; disposition: PolicyDisposition; group: string
  editable: boolean; versioned: boolean; effectiveDated: boolean; source: string; rationale: string; businessConfirmationRequired: boolean
}
export interface PolicyParameterValue { key: string; label: string; group: string; description: string; value: number; editable: boolean }
export interface PolicyRuleVersion {
  ruleKey: string; leaveTypeCode: string; leaveTypeName: string; employmentCategory: string | null; version: number
  effectiveFrom: string; effectiveTo: string | null; status: string; lifecycle: 'ACTIVE' | 'FUTURE_EFFECTIVE' | 'RETIRED'
  parameters: PolicyParameterValue[]; sourceClause: string; origin: 'MIGRATION_SEED' | 'GOVERNED_CHANGE'
  proposalRef: string | null; proposedBy: string | null; approvedBy: string | null; approvedAt: string | null
}
export interface PolicyRule {
  ruleKey: string; leaveTypeCode: string; leaveTypeName: string; employmentCategory: string | null; scope: string
  current: PolicyRuleVersion | null; future: PolicyRuleVersion[]; openProposal: boolean
}
export interface PolicyChange { key: string; label: string; currentValue: number | null; proposedValue: number }
export interface PolicyIssue { code: string; message: string }
export interface PolicyPreview {
  ruleKey: string; category: string; scope: string; valid: boolean; issues: PolicyIssue[]; changes: PolicyChange[]
  currentVersion: number | null; currentEffectiveFrom: string | null; currentEffectiveTo: string | null
  proposedVersion: number; proposedEffectiveFrom: string | null; prospective: boolean; historicalRecalculation: boolean; note: string
}
export interface PolicyProposalRequest { ruleKey: string; changes: Record<string, number>; effectiveFrom: string; reason: string; reference: string }
export interface PolicyProposal {
  proposalRef: string; ruleKey: string; leaveTypeCode: string; employmentCategory: string | null; status: 'PROPOSED' | 'APPROVED' | 'REJECTED'
  baseVersion: number; proposedVersion: number; changes: PolicyChange[]; effectiveFrom: string; reason: string; reference: string
  proposedBy: string; proposedAt: string; decidedBy: string | null; decidedAt: string | null; decisionRemarks: string | null; resultingVersion: number | null
}
export interface PolicyAuditEvent {
  proposalRef: string; ruleKey: string; category: string; action: 'PROPOSED' | 'APPROVED' | 'REJECTED'; statusAfter: string; previousVersion: number; newVersion: number
  previousSnapshot: Record<string, number | null>; newSnapshot: Record<string, number | null>; changedFields: string[]; effectiveFrom: string
  proposedBy: string; proposedAt: string; decidedBy: string | null; actionAt: string; reason: string | null; reference: string | null; scope: string; correlationId: string
}

// --- POST-06: DoPT Roster and Establishment Controls ---
export type RosterMappingRequestStatus = 'DRAFT' | 'SUBMITTED' | 'APPROVED' | 'REJECTED' | 'WITHDRAWN'
export type RosterCategory = 'SC' | 'ST' | 'OBC' | 'EWS' | 'UR'

export interface RosterMappingRequestResponse {
  id: number
  requestNumber: string
  postId: number
  postCode: string
  businessPostCode: string | null
  postTitle: string
  rosterCategory: RosterCategory | null
  rosterPointReference: string | null
  liaisonOfficerReference: string | null
  liaisonOfficerEmployeeId: number | null
  liaisonOfficerEmployeeCode: string | null
  liaisonOfficerEmployeeName: string | null
  verifiedOn: string | null
  effectiveFrom: string | null
  sourceOrderReference: string | null
  sourceOrderDate: string | null
  remarks: string | null
  status: RosterMappingRequestStatus
  submittedBy: string | null
  submittedAt: string | null
  reviewedBy: string | null
  reviewedAt: string | null
  reviewRemarks: string | null
  version: number
  createdAt: string
  updatedAt: string
}

export interface RosterMappingResponse {
  id: number
  postId: number
  postCode: string
  businessPostCode: string | null
  postTitle: string
  requestId: number | null
  requestNumber: string | null
  rosterCategory: RosterCategory
  rosterPointReference: string
  liaisonOfficerReference: string
  liaisonOfficerEmployeeId: number | null
  liaisonOfficerEmployeeCode: string | null
  liaisonOfficerEmployeeName: string | null
  verifiedOn: string
  effectiveFrom: string
  effectiveTo: string | null
  sourceOrderReference: string
  sourceOrderDate: string
  approvedBy: string
  approvedAt: string
  createdAt: string
}

export interface EstablishmentCategoryBreakdown {
  rosterCategory: RosterCategory
  sanctioned: number
  occupied: number
  assignableVacant: number
  frozen: number
  abolished: number
}

export interface EstablishmentSummaryResponse {
  totalSanctioned: number
  totalOccupied: number
  totalAssignableVacant: number
  totalFrozen: number
  totalAbolished: number
  byCategory: EstablishmentCategoryBreakdown[]
}

export interface RosterMappingSubmitRequest {
  targetPostId: number
  rosterCategory: RosterCategory
  rosterPointReference: string
  liaisonOfficerReference: string
  liaisonOfficerEmployeeId?: number | null
  verifiedOn: string
  effectiveFrom: string
  sourceOrderReference: string
  sourceOrderDate: string
  remarks?: string | null
}

export interface RosterMappingApprovalRequest {
  expectedVersion: number
  remarks?: string | null
}

// --- POST-07: Movement Request Workflow ---

export type PostMovementType =
  | 'JOINING_POSTING'
  | 'TRANSFER'
  | 'PROMOTION'
  | 'RELEASE'
  | 'ADDITIONAL_CHARGE'
  | 'ACTING'
  | 'LOOK_AFTER'

export type PostMovementRequestStatus =
  | 'DRAFT'
  | 'SUBMITTED'
  | 'APPROVED'
  | 'REJECTED'
  | 'WITHDRAWN'
  | 'EFFECTIVE'
  | 'CANCELLED'

export interface MovementRequestResponse {
  id: number
  requestNumber: string
  movementType: PostMovementType
  status: PostMovementRequestStatus
  employeeId: number
  employeeCode: string
  employeeName: string
  sourcePostId: number | null
  sourcePostCode: string | null
  sourcePostTitle: string | null
  destinationPostId: number | null
  destinationPostCode: string | null
  destinationPostTitle: string | null
  sourceBusinessPostCode: string | null
  destinationBusinessPostCode: string | null
  effectiveDate: string | null
  orderReference: string | null
  orderDate: string | null
  reason: string | null
  remarks: string | null
  submittedBy: string | null
  submittedAt: string | null
  reviewedBy: string | null
  reviewedAt: string | null
  reviewRemarks: string | null
  version: number
  createdAt: string
  updatedAt: string
}

export interface IncumbencyHistoryResponse {
  id: number
  postId: number
  postCode: string
  postTitle: string
  employeeId: number
  employeeCode: string
  employeeName: string
  assignmentType: 'SUBSTANTIVE' | 'ADDITIONAL_CHARGE' | 'ACTING' | 'LOOK_AFTER'
  startDate: string
  endDate: string | null
  orderReference: string | null
  movementRequestId: number | null
  movementRequestNumber: string | null
  businessPostCode: string | null
  active: boolean
  createdAt: string
}

export interface MovementSubmitRequest {
  movementType: PostMovementType
  employeeId: number
  sourcePostId?: number | null
  destinationPostId?: number | null
  effectiveDate: string
  orderReference: string
  orderDate: string
  reason?: string | null
  remarks?: string | null
}

export interface MovementApprovalRequest {
  expectedVersion: number
  remarks?: string | null
}

// --- POST-08: Post-Based Authority Foundation ---
// Authority belongs to a sanctioned post (configured here); the holder is never stored - it is
// derived read-only from post_incumbency (see PostAuthorityResolver) and carried as the
// resolution* fields below. Liaison Officer stays on the separate Functional Role mechanism.
export type PostAuthorityType = 'HEAD_OF_ORGANISATION' | 'DIRECTOR' | 'HOD' | 'REGIONAL_MANAGER' | 'DPC_MANAGER'
export type PostAuthorityConfigurationRequestType = 'CREATE' | 'DEASSIGN'
export type PostAuthorityConfigurationRequestStatus =
  | 'DRAFT' | 'SUBMITTED' | 'APPROVED' | 'REJECTED' | 'RETURNED' | 'WITHDRAWN'
/** Never silently choose a holder: a screen must always show one of these three. */
export type AuthorityResolutionStatus = 'RESOLVED' | 'VACANT' | 'AMBIGUOUS'

export interface PostAuthorityConfigurationRequestResponse {
  id: number
  requestNumber: string
  requestType: PostAuthorityConfigurationRequestType
  authorityType: PostAuthorityType
  postId: number
  postCode: string
  businessPostCode: string | null
  postTitle: string
  targetConfigurationId: number | null
  departmentId: number | null
  departmentName: string | null
  regionalOfficeId: number | null
  regionalOfficeName: string | null
  dpcId: number | null
  dpcName: string | null
  hodPrecedence: number | null
  effectiveFrom: string | null
  effectiveTo: string | null
  sourceReference: string | null
  remarks: string | null
  status: PostAuthorityConfigurationRequestStatus
  submittedBy: string | null
  submittedAt: string | null
  reviewedBy: string | null
  reviewedAt: string | null
  reviewRemarks: string | null
  version: number
  createdAt: string
  updatedAt: string
}

export interface PostAuthorityConfigurationResponse {
  id: number
  postId: number
  postCode: string
  businessPostCode: string | null
  postTitle: string
  authorityType: PostAuthorityType
  requestId: number | null
  requestNumber: string | null
  departmentId: number | null
  departmentName: string | null
  regionalOfficeId: number | null
  regionalOfficeName: string | null
  dpcId: number | null
  dpcName: string | null
  hodPrecedence: number | null
  effectiveFrom: string
  effectiveTo: string | null
  sourceReference: string
  remarks: string | null
  approvedBy: string
  approvedAt: string
  createdAt: string
  deassignedByRequestId: number | null
  resolutionStatus: AuthorityResolutionStatus | null
  resolutionHolderEmployeeCode: string | null
  resolutionHolderEmployeeName: string | null
  resolutionMessage: string | null
}

export interface PostAuthorityConfigurationSubmitRequest {
  departmentId?: number | null
  regionalOfficeId?: number | null
  dpcId?: number | null
  hodPrecedence?: number | null
  effectiveFrom?: string | null
  effectiveTo?: string | null
  sourceReference: string
  remarks?: string | null
}

export interface PostAuthorityConfigurationApprovalRequest {
  expectedVersion: number
  remarks?: string | null
}

export interface PostAuthorityResolutionResponse {
  authorityType: PostAuthorityType
  departmentId: number | null
  regionalOfficeId: number | null
  dpcId: number | null
  businessDate: string
  status: AuthorityResolutionStatus
  configuredPostId: number | null
  configuredPostCode: string | null
  configuredBusinessPostCode: string | null
  configuredPostTitle: string | null
  holderEmployeeId: number | null
  holderEmployeeCode: string | null
  holderEmployeeName: string | null
  holderAssignmentType: AssignmentType | null
  reasonCode: string | null
  message: string | null
}

// ---------------------------------------------------------------- R4: Sanctioned Scale Groups

export type SanctionedGroupStatus = 'ACTIVE' | 'INACTIVE'
export type SanctionedGroupRequestType = 'CREATE_GROUP' | 'AMEND_GROUP' | 'ACTIVATE_GROUP' | 'DEACTIVATE_GROUP'
export type SanctionedGroupRequestStatus = 'SUBMITTED' | 'APPROVED' | 'REJECTED' | 'WITHDRAWN' | 'RETURNED'
export type CadreType = 'BOARD' | 'EXECUTIVE' | 'STAFF'

export interface SanctionedStrengthGradeScaleEntry {
  id: number
  scaleCode: string
  description: string
}

export interface SanctionedStrengthAllowedCombinationEntry {
  designationId: number
  designationTitle: string
  gradeScaleId: number | null
  scaleCode: string | null
}

export interface SanctionedStrengthGroupResponse {
  id: number
  groupCode: string
  title: string
  cadre: CadreType
  departmentId: number | null
  departmentName: string | null
  roId: number | null
  roName: string | null
  dpcId: number | null
  dpcName: string | null
  sanctionedNumber: number
  effectiveFrom: string
  sourceReference: string
  remarks: string | null
  status: SanctionedGroupStatus
  version: number
  gradeScales: SanctionedStrengthGradeScaleEntry[]
  allowedCombinations: SanctionedStrengthAllowedCombinationEntry[]
  createdAt: string
  updatedAt: string
}

export interface SanctionedStrengthRequestResponse {
  id: number
  requestNumber: string
  requestType: SanctionedGroupRequestType
  targetGroupId: number | null
  targetGroupCode: string | null
  proposedGroupCode: string | null
  proposedTitle: string | null
  proposedCadre: CadreType | null
  proposedDepartmentId: number | null
  proposedRoId: number | null
  proposedDpcId: number | null
  proposedSanctionedNumber: number | null
  proposedEffectiveFrom: string | null
  proposedSourceReference: string | null
  proposedRemarks: string | null
  proposedGradeScaleIds: number[]
  proposedDepartmentName: string | null
  proposedRoName: string | null
  proposedDpcName: string | null
  proposedGradeScales: SanctionedStrengthGradeScaleEntry[]
  proposedCombinations: SanctionedStrengthAllowedCombinationEntry[]
  status: SanctionedGroupRequestStatus
  submittedBy: string | null
  submittedAt: string | null
  reviewedBy: string | null
  reviewedAt: string | null
  reviewRemarks: string | null
  version: number
  createdAt: string
}

// --- Release 5: Post ↔ Sanctioned Group capacity diagnostics ---
export interface PostGroupCapacityResponse {
  groupId: number
  groupCode: string
  title: string
  cadre: string
  asOf: string
  sanctionedCount: number
  seatsActive: number
  seatsOccupied: number
  seatsVacant: number
  seatsUnmapped: number
  capacityRemaining: number
  capacityBreach: boolean
}

export interface PostGroupUnmappedPostResponse {
  postId: number
  postNumber: string | null
  businessPostCode: string | null
  legacyPostCode: string | null
  title: string
  departmentId: number
  departmentName: string
  designationId: number
  designationTitle: string
  roId: number | null
  dpcId: number | null
  gradeSegment: string | null
  vacancyStatus: VacancyStatus
}

export interface PostGroupAssignmentResponse {
  id: number
  postId: number
  postCode: string
  groupId: number
  groupCode: string
  effectiveDate: string
  assignedBy: string
  createdAt: string
}

// ---------------------------------------------------------------- R6: R&P Rules Foundation

export type RpRuleSetStatus = 'ACTIVE' | 'INACTIVE'
export type RpRuleSetRequestStatus = 'SUBMITTED' | 'APPROVED' | 'REJECTED' | 'WITHDRAWN' | 'RETURNED'
export type RpRuleSetRequestType = 'CREATE_RULE' | 'AMEND_RULE' | 'ACTIVATE_RULE' | 'DEACTIVATE_RULE'
export type RpPromotionMode = 'IN_SITU' | 'CROSS_GROUP'

export interface RpGradeScaleEntry {
  id: number
  scaleCode: string
  hierarchyLevel: number
}

export interface RpRuleSetResponse {
  id: number
  ruleSetCode: string
  title: string
  cadre: string
  departmentId: number | null
  departmentName: string | null
  roId: number | null
  roName: string | null
  dpcId: number | null
  dpcName: string | null
  feederGroupId: number
  feederGroupCode: string
  feederGroupTitle: string
  targetGroupId: number
  targetGroupCode: string
  targetGroupTitle: string
  promotionMode: RpPromotionMode
  effectiveFrom: string
  effectiveTo: string | null
  sourceReference: string
  remarks: string | null
  status: RpRuleSetStatus
  version: number
  predecessorId: number | null
  feederScales: RpGradeScaleEntry[]
  targetScales: RpGradeScaleEntry[]
  createdAt: string
  updatedAt: string
}

export interface RpRuleSetRequestResponse {
  id: number
  requestNumber: string
  requestType: RpRuleSetRequestType
  targetRuleSetId: number | null
  targetRuleSetCode: string | null
  proposedRuleSetCode: string | null
  proposedTitle: string | null
  proposedCadre: string | null
  proposedFeederGroupId: number | null
  proposedFeederGroupCode: string | null
  proposedTargetGroupId: number | null
  proposedTargetGroupCode: string | null
  proposedPromotionMode: RpPromotionMode | null
  proposedEffectiveFrom: string | null
  proposedEffectiveTo: string | null
  proposedSourceReference: string | null
  proposedRemarks: string | null
  status: RpRuleSetRequestStatus
  submittedBy: string | null
  submittedAt: string | null
  reviewedBy: string | null
  reviewedAt: string | null
  reviewRemarks: string | null
  version: number
  proposedFeederScales: RpGradeScaleEntry[]
  proposedTargetScales: RpGradeScaleEntry[]
  createdAt: string
  updatedAt: string
}

export interface RpPromotionPathPreviewResponse {
  pathExists: boolean
  ruleSetCode: string | null
  ruleSetTitle: string | null
  ruleEffectiveFrom: string | null
  ruleEffectiveTo: string | null
  promotionMode: RpPromotionMode | null
  targetScalePermitted: boolean
  targetGroupSanctionedCount: number
  targetGroupSeatsActive: number
  targetGroupSeatsVacant: number
  rejectionReasons: string[]
}

// ─── R7: Vacancy & Eligibility Diagnostics ───────────────────────────────────

export type EligibilityReasonCode =
  | 'NO_APPROVED_RULE'
  | 'RULE_WRONG_SCOPE'
  | 'FEEDER_SCALE_NOT_IN_RULE'
  | 'TARGET_SCALE_NOT_PERMITTED'
  | 'CROSS_CADRE_PATH'
  | 'NO_TARGET_CAPACITY'
  | 'MISSING_POST_FACTS'
  | 'AMBIGUOUS_POST_FACTS'
  | 'INCOMPLETE_EMPLOYEE_DATA'
  | 'ELIGIBLE'

export interface ScaleVacancyEntry {
  scaleId: number
  scaleCode: string
  hierarchyLevel: number
  activePostCount: number
  occupiedCount: number
  vacantCount: number
}

export interface GroupVacancyDiagnosticResponse {
  groupId: number
  groupCode: string
  groupTitle: string
  cadre: string
  asOf: string
  sanctionedCount: number
  activePostCount: number
  occupiedCount: number
  vacantCount: number
  byScale: ScaleVacancyEntry[]
}

export interface EmployeeEligibilityResponse {
  employeeId: number
  employeeCode: string
  asOf: string
  substantivePostId: number | null
  feederGroupId: number | null
  feederGroupCode: string | null
  feederScaleId: number | null
  feederScaleCode: string | null
  targetGroupId: number | null
  targetGroupCode: string | null
  matchedRuleSetId: number | null
  matchedRuleSetCode: string | null
  eligible: boolean
  reasons: EligibilityReasonCode[]
}

export interface CandidateEligibilityEntry {
  employeeId: number
  employeeCode: string
  employeeName: string
  eligible: boolean
  reasons: EligibilityReasonCode[]
}

export interface RpCaseDTO { id: string; caseNumber: string; caseType: string; status: string; cutOffDate: string; validUntil: string | null; createdBy: string; approvedBy: string | null }
export interface RpScoreRecordRequestDTO { candidateId: number; written: number; apar: number; service: number; postScore?: number | null; moderationReason?: string | null }
export interface RpPanelApprovalRequestDTO { entries: Array<{ employeeId: number; meritRank: number; reserve: boolean }> }
export interface DriftReportDTO { postId: number; postCode: string; reasons: Array<'ABOLISHED_OR_INACTIVE' | 'FROZEN' | 'OCCUPIED' | 'IDENTITY_CHANGED'> }

// --- Employee Claims & Bill Workspace (ClaimsBillWorkspaceController / ArrearBillController / ClaimSupplementaryBillController) ---

export type PaymentReadySourceType = 'CEA_REIMBURSEMENT' | 'LEAVE_ENCASHMENT' | 'TADA_REIMBURSEMENT' | 'MEDICAL_REIMBURSEMENT'
export type PaymentChannel = 'SALARY_BATCH' | 'SUPPLEMENTARY_BILL'

/**
 * salaryBatchEligible is false for a payroll-inactive employee (not EmployeeStatus.ACTIVE) - never
 * offer the SALARY_BATCH channel in that case (the backend rejects it outright regardless).
 * paymentChannel is null until HR Bill has decided (CEA/Leave Encashment never offer a choice -
 * always 'SALARY_BATCH' here since they already auto-flow into the next batch, unchanged).
 */
export interface PaymentReadyItemResponse {
  sourceType: PaymentReadySourceType
  sourceId: number
  employeeId: number
  employeeCode: string
  employeeName: string
  amount: number
  reference: string | null
  status: string
  salaryBatchEligible: boolean
  paymentChannel: PaymentChannel | null
}

export type ReadinessStatus = 'BLOCKER' | 'WARNING' | 'READY' | 'NOT_APPLICABLE'

export interface ReadinessItem {
  code: string
  category: string
  status: ReadinessStatus
  label: string
  detail: string
  affectedEmployeeCount: number | null
  expectedTotal: number | null
  drillDownUrl: string | null
}

export interface PayrollReadinessResponse {
  cycleYear: number
  cycleMonth: number
  items: ReadinessItem[]
  calculationAllowed: boolean
}

export type ClaimSupplementaryBillStatus = 'PENDING_AUTHORIZATION' | 'AUTHORIZED' | 'PAID' | 'FAILED' | 'REVERSED' | 'CANCELLED'

/** POST /api/v1/claims-bill/{tada|medical}/{claimId}/pickup response - ClaimsBillWorkspaceController.ChannelDecisionResponse. */
export interface ChannelDecisionResponse {
  id: number
  sourceType: string
  sourceId: number
  employeeId: number
  paymentChannel: PaymentChannel | null
  pickedUpForPayment: boolean
}

export type ArrearBillType = 'PAY_FIXATION' | 'PROMOTION' | 'INCREMENT' | 'PAY_REVISION' | 'ATTENDANCE_LWP_CORRECTION' | 'CLAIM_CORRECTION_TOPUP'
export type ArrearBillBatchStatus = 'DRAFT' | 'HR_VERIFIED' | 'HR_FINALIZED' | 'ROUTED' | 'REJECTED' | 'CANCELLED'

/** ArrearBillController.BatchResponse. */
export interface ArrearBillBatchResponse {
  id: number
  arrearType: ArrearBillType
  sourceOrderRef: string
  sourceOrderDate: string
  retroPeriodFrom: string | null
  retroPeriodTo: string | null
  status: ArrearBillBatchStatus
  remarks: string | null
  preparedByEmployeeId: number | null
  verifiedByEmployeeId: number | null
  finalizedByEmployeeId: number | null
}

/** ArrearBillController.LineResponse. */
export interface ArrearBillLineResponse {
  id: number
  employeeId: number
  employeeName: string
  employeeCode: string
  arrearType: ArrearBillType
  sourceOrderRef: string
  grossArrearAmount: number
  cpfEmployerContributionArrear: number
  npsEmployerContributionArrear: number
  deductionsAmount: number
  netPayableAmount: number
  paymentMethod: string
  paymentChannel: PaymentChannel
  salaryBatchEligible: boolean
  claimSupplementaryBillId: number | null
}

// --- TA/DA Policy & Entitlement (TadaMasterGovernanceController / EssTadaEntitlementController) ---
// tada_rate_master is blank and was never an authoritative policy source - it is not represented
// here. The authoritative policy source is five tables: tada_journey_entitlement,
// tada_road_entitlement, tada_local_tour_entitlement, tada_outstation_entitlement,
// tada_da_duration_slab (see TadaPolicyRuleCatalogResponse's nested rule types below).

export type TadaMasterChangeStatus = 'DRAFT' | 'SUBMITTED' | 'VERIFIED' | 'PUBLISHED' | 'REJECTED'
export type TadaChangeTargetType = 'RATE' | 'JOURNEY_ENTITLEMENT'
export type TadaChangeAction = 'ADD' | 'AMEND' | 'REVOKE'

export interface TadaPolicySummaryResponse {
  id: number
  policyCode: string
  policyName: string
  status: string
  scope: string
  approvalReference: string
  version: number
  effectiveFrom: string
  effectiveTo: string | null
}

export interface TadaJourneyEntitlementResponse {
  id: number
  policyId: number
  policyCode: string
  gradeScaleId: number
  scaleCode: string
  journeyMode: string
  travelCategory: string
  admissible: boolean
  classCode: string | null
  classLabel: string | null
  fareBasis: string | null
  fareLimit: number | null
  conditions: string | null
  active: boolean
  applicableForLtc: boolean
  applicableForTour: boolean
  createdAt: string
}
export interface TadaDurationRule { id: number; applicableTo: string; minMinutes: number | null; minInclusive: boolean; maxMinutes: number | null; maxInclusive: boolean; ratePercent: number; sourceCondition: string; active: boolean }
export interface TadaLocalTourRule { id: number; gradeScaleId: number; scaleCode: string; minimumDistanceKm: number; rateBasis: string; dailyRate: number | null; conditions: string | null; active: boolean }
export interface TadaOutstationRule { id: number; gradeScaleId: number; scaleCode: string; cityCategory: string; roomRentBasis: string; roomRentAmount: number | null; daBasis: string; daAmount: number | null; conditions: string | null; active: boolean }
export interface TadaRoadRule { id: number; gradeScaleId: number; scaleCode: string; vehicleType: string; admissible: boolean; fareBasis: string; ratePerKm: number | null; maxAmount: number | null; conditions: string | null; active: boolean }

export interface TadaPolicyRuleCatalogResponse {
  policyId: number; policyCode: string; policyName: string; effectiveFrom: string; effectiveTo: string | null
  durationRules: TadaDurationRule[]
  localTourRules: TadaLocalTourRule[]
  outstationRules: TadaOutstationRule[]
  roadRules: TadaRoadRule[]
  journeyRules: TadaJourneyEntitlementResponse[]
}

export interface EmployeeTadaEntitlementResponse {
  employeeId: number
  designationId: number | null
  designationTitle: string | null
  gradeScaleId: number | null
  scaleCode: string | null
  regionalOfficeCityClass: string | null
  policy: TadaPolicySummaryResponse | null
  journeyEntitlements: TadaJourneyEntitlementResponse[]
  roadEntitlements: TadaRoadRule[]
  localTourEntitlements: TadaLocalTourRule[]
  outstationEntitlements: TadaOutstationRule[]
  durationRules: TadaDurationRule[]
  notes: string[]
}

// ---- TA1: TA/DA & LTC Claims employee portal - guided-submission claim (Step 1), Journey Event
// Log (Step 1A), Overnight Stay Intimation (Step 1B). See TravelClaimController. ----

export type TravelClaimStatus = 'DRAFT' | 'SUBMITTED' | 'RETURNED_FOR_CORRECTION' | 'HR_VERIFIED' | 'HR_APPROVED' | 'HR_REJECTED' | 'FINANCIALLY_APPROVED' | 'FINANCIALLY_REJECTED' | 'CANCELLED'
export type TravelClaimJourneyMode = 'AIR' | 'RAIL' | 'ROAD' | 'WATER'
export type TravelClaimTourNature = 'LOCAL_TOUR' | 'OUTSTATION'
/** Legacy free-text declaration, retained only on historical rows. New legs/stays link a canonical Tour Location instead. */
export type TravelClaimTourLocationCityCategory = 'X_CITY' | 'OTHERS'
export type TravelClaimAccommodationType = 'HOTEL' | 'GUEST_HOUSE' | 'OFFICIAL_ACCOMMODATION' | 'OTHER'
/** Canonical city class derived solely from the linked Tour Location -> city_categories -> hra_categories. */
export type TravelClaimTadaCityClass = 'X_CITY' | 'OTHERS'

// ---- V215: Tour Locations - canonical city picker shared by legs/stays within one claim ----

export interface TravelClaimCityLookupResponse {
  cityId: number
  cityName: string
  stateCode: string
  tadaCityClass: TravelClaimTadaCityClass
}

export interface TravelClaimTourLocationRequest {
  cityId: number
  arrivalDateTime: string
}

export interface TravelClaimTourLocationResponse {
  id: number
  cityId: number
  cityName: string
  stateCode: string
  tadaCityClass: TravelClaimTadaCityClass
  sequenceNo: number
  arrivalDateTime: string
}

export interface TravelClaimRequest {
  priorApprovalReference: string | null
  priorApprovalDate: string | null
  purpose: string | null
  approvalParticulars: string | null
  tourStartDate: string | null
  tourEndDate: string | null
  tourNature: TravelClaimTourNature | null
  advanceReceived: number | null
  claimRemarks: string | null
}

export interface TravelClaimResponse {
  id: number
  claimRef: string | null
  employeeInternalId: number
  employeeCode: string
  status: TravelClaimStatus
  priorApprovalReference: string | null
  priorApprovalDate: string | null
  purpose: string | null
  approvalParticulars: string | null
  tourStartDate: string | null
  tourEndDate: string | null
  tourNature: TravelClaimTourNature | null
  travelMode: string | null
  fromStation: string | null
  toStation: string | null
  advanceReceived: number | null
  claimRemarks: string | null
  createdAt: string
  submittedAt: string | null
  version: number | null
  /** TA4: read-only. Whether HR Bill Section has received the signed physical bill/invoices. */
  physicalBillStatus: TravelClaimPhysicalBillStatus
  physicalBillStatusAt: string | null

  /** TA5: read-only, employee-facing composite Finance stage. Null before HR forwards the claim. */
  financeStageLabel: TravelClaimFinanceStageLabel | null
}

export interface TravelClaimJourneyLegRequest {
  departureStation: string
  departureDate: string
  departureTime: string | null
  arrivalStation: string
  arrivalDate: string
  arrivalTime: string | null
  journeyMode: TravelClaimJourneyMode
  travelClass: string | null
  distanceKm: number | null
  ticketOrReceiptNumber: string | null
  fareAmount: number | null
  ordinaryRoadMileageRate: number | null
  admissibleRoadMileageRate: number | null
  railConnected: boolean | null
  officeArranged: boolean | null
  nonReimbursableReason: string | null
  outOfTourException: boolean | null
  outOfTourExceptionReason: string | null
  purpose: string | null
  remarks: string | null
  /** Legacy read-only fact; new journey legs do not accept tour nature. */
  tourNature: TravelClaimTourNature | null
  travelCategory: string | null
  roadVehicleType: string | null
  /** Always null on new/updated legs - rejected by the server if set. The canonical city class comes only from tourLocationId. */
  tourLocationCityCategory: null
  selfVehicleMileageClaim: boolean | null
  /** Optional - HQ/local-transit legs may omit a Tour Location; destination/outstation legs link one. */
  tourLocationId: number | null
}

export interface TravelClaimJourneyLegResponse {
  id: number
  claimId: number
  sequenceNo: number
  departureStation: string
  departureDate: string
  departureTime: string | null
  arrivalStation: string
  arrivalDate: string
  arrivalTime: string | null
  journeyMode: string
  travelClass: string | null
  distanceKm: number | null
  ticketOrReceiptNumber: string | null
  fareAmount: number | null
  ordinaryRoadMileageRate: number | null
  admissibleRoadMileageRate: number | null
  railConnected: boolean | null
  officeArranged: boolean
  nonReimbursableReason: string | null
  outOfTourException: boolean
  outOfTourExceptionReason: string | null
  purpose: string | null
  remarks: string | null
  tourNature: string | null
  travelCategory: string | null
  roadVehicleType: string | null
  tourLocationCityCategory: string | null
  selfVehicleMileageClaim: boolean
  tourLocationId: number | null
}

export interface TravelClaimOvernightStayRequest {
  stayDate: string
  cityOrLocation: string
  hotelOrGuestHouseName: string | null
  checkInDateTime: string
  checkOutDateTime: string
  numberOfNights: number
  accommodationType: TravelClaimAccommodationType
  intimationReference: string | null
  outOfTourException: boolean | null
  outOfTourExceptionReason: string | null
  remarks: string | null
  /** Always null on new/updated stays - rejected by the server if set. The canonical city class comes only from tourLocationId. */
  tourLocationCityCategory: null
  claimedAmount: number | null
  /** Required - every overnight stay must link a canonical Tour Location. */
  tourLocationId: number
}

export interface TravelClaimOvernightStayResponse {
  id: number
  claimId: number
  sequenceNo: number
  stayDate: string
  cityOrLocation: string
  hotelOrGuestHouseName: string | null
  checkInDateTime: string
  checkOutDateTime: string
  numberOfNights: number | null
  accommodationType: string
  intimationReference: string | null
  outOfTourException: boolean
  outOfTourExceptionReason: string | null
  remarks: string | null
  tourLocationCityCategory: string | null
  claimedAmount: number | null
  tourLocationId: number | null
}

export interface TravelClaimActionHistoryEntry {
  id: number
  actionType: string
  actorEmployeeId: number | null
  actorEmployeeCode: string | null
  fromStatus: string | null
  toStatus: string | null
  actionReason: string | null
  supplementaryData: string | null
  actedAt: string
}

// ---- TA2: read-only TA/DA eligibility/calculation preview over a Travel Claim's TA1 facts ----

export interface TravelClaimJourneyLegCalculation { legId: number; sequenceNo: number; journeyMode: string | null; travelCategory: string | null; state: string; reason: string | null; policyRowId: number | null; fareBasis: string | null; eligibleAmount: number | null }
export interface TravelClaimRoadLegCalculation { legId: number; sequenceNo: number; roadVehicleType: string | null; state: string; reason: string | null; policyRowId: number | null; fareBasis: string | null; eligibleAmount: number | null }
export interface TravelClaimLocalTourDayCalculation { date: string; state: string; reason: string | null; policyRowId: number | null; minimumDistanceKm: number | null; distanceTravelledKm: number | null; dailyRate: number | null; eligibleAmount: number | null }
export interface TravelClaimAccommodationDayCalculation { date: string; cityCategory: string | null; state: string; reason: string | null; policyRowId: number | null; roomRentBasis: string | null; ceilingAmount: number | null; amountDeferredToTa3: boolean }
export interface TravelClaimDayWiseDaCalculation { date: string; minutesAway: number; tourNature: string | null; cityCategory: string | null; incompleteInput: boolean; incompleteReason: string | null; state: string; reason: string | null; policyRowId: number | null; daBasis: string | null; ratePercent: number | null; eligibleAmount: number | null; amountDeferredToTa3: boolean; ceilingAmount: number | null }
export interface TravelClaimComponentTotals { journeyTotal: number | null; roadTotal: number | null; localTourTotal: number | null; accommodationTotal: number | null; daTotal: number | null; grandTotal: number | null }

export interface TravelClaimCalculationResponse {
  snapshotId: number
  claimId: number
  snapshotVersion: number
  policyId: number | null
  policyCode: string | null
  policyVersion: number | null
  journeyEligibility: TravelClaimJourneyLegCalculation[]
  roadEligibility: TravelClaimRoadLegCalculation[]
  localTourEligibility: TravelClaimLocalTourDayCalculation[]
  accommodation: TravelClaimAccommodationDayCalculation[]
  dayWiseDa: TravelClaimDayWiseDaCalculation[]
  totals: TravelClaimComponentTotals
  hasIncompleteInput: boolean
  hasPolicyConfigurationGap: boolean
  hasNonAdmissibleItem: boolean
  hasAmountDeferredToTa3: boolean
  warningsAndGaps: string[]
  createdAt: string
  createdBy: string
}

// ---- TA3: document evidence, employee-claimed DA register, above-ceiling declarations ----

export type TravelClaimDocumentCategory =
  | 'TOUR_PRIOR_APPROVAL'
  | 'AIR_TICKET'
  | 'RAIL_TICKET'
  | 'ROAD_TICKET'
  | 'ACCOMMODATION_BILL'
  | 'LOCAL_CONVEYANCE_RECEIPT'
  | 'ABOVE_CEILING_JUSTIFICATION'
  | 'OTHER'

export interface TravelClaimDocumentResponse {
  id: number
  claimId: number
  category: TravelClaimDocumentCategory
  legId: number | null
  legSequenceNo: number | null
  stayId: number | null
  staySequenceNo: number | null
  employeeDocumentId: number
  originalFilename: string | null
  mimeType: string | null
  fileSizeBytes: number | null
  uploadedAt: string
  uploadedByEmployeeCode: string
}

export interface TravelClaimDaClaimLineRequest {
  tourDate: string
  claimedAmount: number
}

export interface TravelClaimDaClaimLineResponse {
  id: number
  claimId: number
  tourDate: string
  claimedAmount: number
  calculationSnapshotId: number | null
}

export interface TravelClaimAboveCeilingExceedance {
  calculationSnapshotId: number
  calculationSnapshotVersion: number
  componentType: 'JOURNEY_LEG' | 'ROAD_LEG' | 'ACCOMMODATION_STAY' | 'DA_DATE'
  legId: number | null
  legSequenceNo: number | null
  stayId: number | null
  staySequenceNo: number | null
  daClaimLineId: number | null
  tourDate: string | null
  claimedAmount: number
  ceilingAmount: number
  declared: boolean
}

export interface TravelClaimAboveCeilingDeclarationRequest {
  componentType: 'JOURNEY_LEG' | 'ROAD_LEG' | 'ACCOMMODATION_STAY' | 'DA_DATE'
  legId: number | null
  stayId: number | null
  tourDate: string | null
  reason: string
  supportingDocumentId: number
}

export interface TravelClaimAboveCeilingDeclarationResponse {
  id: number
  claimId: number
  calculationSnapshotId: number
  calculationSnapshotVersion: number
  componentType: string
  legId: number | null
  stayId: number | null
  daClaimLineId: number | null
  tourDate: string | null
  claimedAmount: number
  ceilingAmount: number
  reason: string
  supportingDocumentId: number
  status: string
  declaredAt: string
  declaredByEmployeeCode: string
}

// ---- TA4: HR Bill Receipt and Verification workspace. See TravelClaimPhysicalBillReceiptController. ----

export type TravelClaimPhysicalBillStatus = 'PENDING' | 'RECEIVED' | 'NOT_RECEIVED'

export interface TravelClaimPhysicalBillReceiptRequest {
  decision: 'RECEIVED' | 'NOT_RECEIVED'
  remarks: string | null
}

export interface TravelClaimPhysicalBillRevokeRequest {
  reason: string
}

export interface TravelClaimPhysicalBillForwardRequest {
  remarks: string | null
}

export interface TravelClaimPhysicalBillReceiptResponse {
  claimId: number
  claimRef: string | null
  employeeCode: string
  employeeName: string
  status: TravelClaimStatus
  physicalBillStatus: TravelClaimPhysicalBillStatus
  physicalBillStatusAt: string | null
  physicalBillStatusByEmployeeCode: string | null
  physicalBillRemarks: string | null
  physicalBillCheckCompletedAt: string | null
  physicalBillCheckCompletedByEmployeeCode: string | null
  submittedAt: string | null
  version: number | null
}

export interface TravelClaimPhysicalBillWorkspaceItem {
  claimId: number
  claimRef: string | null
  employeeCode: string
  employeeName: string
  designation: string | null
  officeName: string | null
  status: TravelClaimStatus
  physicalBillStatus: TravelClaimPhysicalBillStatus
  grandTotal: number | null
  createdAt: string
  submittedAt: string | null
  physicalBillStatusAt: string | null
  physicalBillCheckCompletedAt: string | null
}

// ---- TA5: Finance Bill Examination, Approval, and Payment Recording workspace (V219) ----------

export type TravelClaimFinanceBillStatus = 'PENDING_EXAMINATION' | 'UNDER_EXAMINATION' | 'RETURNED_TO_HR' | 'APPROVED'

/** Employee-facing composite stage - never reveals internal Finance notes/reasons or payment reference/bank details. */
export type TravelClaimFinanceStageLabel =
  | 'FORWARDED_TO_FINANCE'
  | 'UNDER_FINANCE_EXAMINATION'
  | 'RETURNED_TO_HR'
  | 'FINANCE_APPROVED'
  | 'PAYMENT_PREPARED'
  | 'PAYMENT_RECORDED'

export interface TravelClaimFinanceWorkspaceItem {
  claimId: number
  claimRef: string | null
  employeeCode: string
  employeeName: string
  designation: string | null
  officeName: string | null
  status: TravelClaimStatus
  financeBillStatus: TravelClaimFinanceBillStatus
  grandTotal: number | null
  advanceReceived: number | null
  suggestedNetClaim: number | null
  financeApprovedNetClaim: number | null
  financeNetPayableAmount: number | null
  submittedAt: string | null
  hrForwardedAt: string | null
  financeBillStatusAt: string | null
}

/** Read-only view of the ClaimSupplementaryBill created on Finance approval - payment preparation/approval/release/correction itself happens on the existing Employee Claims & Bill Workspace supplementary-bills screen, never here. */
export interface TravelClaimFinancePaymentStatus {
  supplementaryBillId: number
  status: 'PENDING_AUTHORIZATION' | 'AUTHORIZED' | 'PAID' | 'FAILED' | 'REVERSED' | 'CANCELLED'
  payeeVerified: boolean
  makerEmployeeCode: string
  authorizerEmployeeCode: string | null
  paymentReference: string | null
  paymentDate: string | null
  failureReason: string | null
  correctionReference: string | null
  updatedAt: string | null
}

export interface TravelClaimFinanceDetailResponse {
  claimId: number
  claimRef: string | null
  employeeCode: string
  employeeName: string
  designation: string | null
  officeName: string | null
  status: TravelClaimStatus

  tourStartDate: string | null
  tourEndDate: string | null
  tourNature: TravelClaimTourNature | null
  fromStation: string | null
  toStation: string | null
  advanceReceived: number | null

  calculationSnapshotId: number | null
  calculationSnapshotVersion: number | null
  journeyComponentTotal: number | null
  roadComponentTotal: number | null
  localTourComponentTotal: number | null
  accommodationComponentTotal: number | null
  daComponentTotal: number | null
  grandTotal: number | null
  suggestedNetClaim: number | null

  physicalBillStatus: TravelClaimPhysicalBillStatus
  physicalBillStatusAt: string | null
  physicalBillStatusByEmployeeCode: string | null
  physicalBillCheckCompletedAt: string | null

  financeBillStatus: TravelClaimFinanceBillStatus
  financeBillStatusAt: string | null
  financeBillStatusByEmployeeCode: string | null
  financeExaminationNote: string | null
  financeReturnReason: string | null
  financeApprovedNetClaim: number | null
  financeDeductionAmount: number | null
  financeDeductionReason: string | null
  financeNetPayableAmount: number | null

  payment: TravelClaimFinancePaymentStatus | null

  submittedAt: string | null
  version: number | null
}

export interface TravelClaimFinanceExaminationRequest {
  note: string | null
}

export interface TravelClaimFinanceReturnRequest {
  reason: string
}

export interface TravelClaimFinanceApproveRequest {
  approvedNetClaim: number
  deductionAmount: number | null
  deductionReason: string | null
  remarks: string | null
}

export interface TadaChangeRequestRequest {
  targetType: TadaChangeTargetType
  action: TadaChangeAction
  targetEntitlementId: number | null
  proposedFields: Record<string, unknown>
  effectiveFrom: string
  justification: string
}

export interface TadaChangeRequestResponse {
  id: number
  requestNumber: string
  targetType: TadaChangeTargetType
  action: TadaChangeAction
  targetEntitlementId: number | null
  proposedPayload: { proposed: Record<string, unknown>; previous: Record<string, unknown> }
  effectiveFrom: string
  justification: string
  status: TadaMasterChangeStatus
  createdBy: number
  submittedBy: number | null
  submittedAt: string | null
  verifiedBy: number | null
  verifiedAt: string | null
  verifyRemarks: string | null
  decidedBy: number | null
  decidedAt: string | null
  decisionRemarks: string | null
  createdAt: string
  updatedAt: string
}

// --- Medical Bill Workspace (MED-1 through MED-10) ---

export type MedicalRateCategory = 'CONSULTATION' | 'ACCOMMODATION' | 'INVESTIGATION' | 'PROCEDURE' | 'PACKAGE' | 'AYURVEDA' | 'SPECTACLES' | 'MEDICINE'
export type MedicalRateMasterStatus = 'PENDING_REVIEW' | 'ACTIVE' | 'INACTIVE' | 'REJECTED' | 'SUPERSEDED'
export type MedicalClaimDocumentType = 'PRESCRIPTION' | 'CONSULTATION_RECEIPT' | 'PHARMACY_INVOICE' | 'DIAGNOSTIC_INVOICE'
  | 'HOSPITAL_BILL' | 'DISCHARGE_SUMMARY' | 'REFERRAL' | 'ESTIMATE_COUNSELLING' | 'DECLARATION' | 'CERTIFICATE' | 'OTHER'
export type MedicalDocumentIdentificationStatus = 'PENDING_IDENTIFICATION' | 'IDENTIFIED'
export type MedicalDocumentExtractionStatus = 'NOT_ATTEMPTED' | 'UNAVAILABLE' | 'EXTRACTED' | 'LOW_CONFIDENCE'
export type MedicalAdmissibilityStatus = 'MATCHED' | 'NO_RATE_MASTER_MATCH' | 'UNRESOLVED_NO_ITEM_CODE' | 'UNRESOLVED_NO_SERVICE_DATE'
export type MedicalPhysicalBillStatus = 'PENDING' | 'RECEIVED' | 'NOT_RECEIVED'
export type MedicalFinanceBillStatus = 'PENDING_EXAMINATION' | 'UNDER_EXAMINATION' | 'RETURNED_TO_BILL_SECTION' | 'SANCTIONED'
export type MedicalClaimActionType = 'PHYSICAL_BILL_RECEIVE' | 'PHYSICAL_BILL_NOT_RECEIVED' | 'PHYSICAL_BILL_REVOKE'
  | 'PHYSICAL_BILL_CHECK_COMPLETE' | 'HR_LINE_OVERRIDE' | 'HR_RETURN_TO_EMPLOYEE' | 'HR_FORWARD_TO_FINANCE' | 'HR_REJECT'
  | 'HR_REFORWARD_TO_FINANCE' | 'FINANCE_EXAMINATION_NOTE' | 'FINANCE_RETURN_TO_BILL_SECTION' | 'FINANCE_SANCTION' | 'FINANCE_REJECT'
  | 'DF_CONCURRENCE' | 'DF_NON_CONCURRENCE' | 'MD_APPROVAL' | 'MD_NON_APPROVAL'
export type MedicalClaimAuthorityDecisionType = 'DF_CONCURRENCE' | 'DF_NON_CONCURRENCE' | 'MD_APPROVAL' | 'MD_NON_APPROVAL'
/** Shared with the (disabled) legacy TadaClaim lifecycle - DRAFT -> SUBMITTED -> VERIFIED_BY_HR -> APPROVED_BY_FINANCE, or REJECTED. */
export type MedicalReimbursementClaimStatus = 'DRAFT' | 'SUBMITTED' | 'VERIFIED_BY_HR' | 'APPROVED_BY_FINANCE' | 'REJECTED'

// ---- MED-1: Policy & Rate Masters ----

export interface MedicalRateMasterResponse {
  id: number
  category: MedicalRateCategory
  itemCode: string
  itemName: string
  gradeScaleId: number | null
  gradeScaleCode: string | null
  unit: string
  rateAmount: number
  recurrenceMonths: number | null
  conditions: string | null
  providerConditions: string | null
  sourceDocument: string
  sourcePage: string | null
  amendmentReference: string | null
  effectiveFrom: string
  effectiveTo: string | null
  status: MedicalRateMasterStatus
  version: number
  submittedById: number | null
  submittedByCode: string | null
  submittedAt: string
  reviewedById: number | null
  reviewedByCode: string | null
  reviewedAt: string | null
  reviewRemarks: string | null
  supersededById: number | null
  supersededAt: string | null
}

export interface MedicalRateMasterRequest {
  category: MedicalRateCategory
  itemCode: string
  itemName: string
  gradeScaleId: number | null
  unit: string
  rateAmount: number
  recurrenceMonths: number | null
  conditions: string | null
  providerConditions: string | null
  sourceDocument: string
  sourcePage: string | null
  amendmentReference: string | null
  effectiveFrom: string
  effectiveTo: string | null
}

export interface MedicalRateMasterReviewRequest {
  remarks: string | null
}

/** Employee-facing eligibility lookup - never exposes maker/checker/review fields. */
export interface MedicalRateLookupResponse {
  category: MedicalRateCategory
  itemCode: string
  itemName: string
  gradeScaleCode: string
  unit: string
  rateAmount: number
  recurrenceMonths: number | null
  conditions: string | null
  providerConditions: string | null
  sourceDocument: string
  sourcePage: string | null
  effectiveFrom: string
}

// ---- MED-2/3: Claims portal, documents, bill lines, submissions ----

export interface MedicalClaimBillLineDocumentResponse {
  id: number
  claimDocumentId: number
  documentType: MedicalClaimDocumentType
  pageStart: number | null
  pageEnd: number | null
}

export interface MedicalClaimBillLineResponse {
  id: number
  claimId: number
  category: MedicalRateCategory
  itemCode: string | null
  itemName: string
  providerName: string | null
  serviceDate: string | null
  claimedAmount: number
  quantity: number | null
  unit: string | null
  remarks: string | null
  linkedDocuments: MedicalClaimBillLineDocumentResponse[]
}

export interface MedicalClaimBillLineRequest {
  category: MedicalRateCategory
  itemCode: string | null
  itemName: string
  providerName: string | null
  serviceDate: string | null
  claimedAmount: number
  quantity: number | null
  unit: string | null
  remarks: string | null
}

export interface MedicalClaimBillLineDocumentLinkRequest {
  claimDocumentId: number
  pageStart: number | null
  pageEnd: number | null
}

export interface MedicalClaimDocumentResponse {
  id: number
  claimId: number
  documentType: MedicalClaimDocumentType
  pageStart: number | null
  pageEnd: number | null
  identificationStatus: MedicalDocumentIdentificationStatus
  providerName: string | null
  documentDate: string | null
  invoiceNumber: string | null
  amount: number | null
  extractionStatus: MedicalDocumentExtractionStatus
  extractionReasonCode: string | null
  extractedProviderName: string | null
  extractedDocumentDate: string | null
  extractedInvoiceNumber: string | null
  extractedAmount: number | null
  extractionConfidence: number | null
  employeeDocumentId: number
  originalFilename: string | null
  mimeType: string | null
  fileSizeBytes: number | null
  uploadedAt: string
  uploadedByEmployeeCode: string
}

export interface MedicalClaimDocumentIdentifyRequest {
  documentType: MedicalClaimDocumentType
  pageStart: number | null
  pageEnd: number | null
  providerName: string | null
  documentDate: string | null
  invoiceNumber: string | null
  amount: number | null
}

export interface MedicalClaimDraftRequest {
  dependentId: number | null
}

export interface MedicalClaimTreatmentEpisodeRequest {
  treatmentDescription: string | null
  illnessLocation: string | null
  treatmentStartDate: string | null
  treatmentCompletionDate: string | null
  continuingTreatment: boolean
}

export interface MedicalClaimResponse {
  id: number
  claimNumber: string
  employeeId: number
  employeeCode: string
  dependentId: number | null
  dependentName: string | null
  totalClaimedAmount: number
  totalAllowedAmount: number | null
  status: MedicalReimbursementClaimStatus
  submissionDate: string | null
  verifiedBy: string | null
  approvedByFinance: string | null
  treatmentDescription: string | null
  illnessLocation: string | null
  treatmentStartDate: string | null
  treatmentCompletionDate: string | null
  continuingTreatment: boolean
  currentVersion: number
  draftPreparationStatus: MedicalDraftPreparationStatus
  createdAt: string
  updatedAt: string
  items: unknown[]
  billLines: MedicalClaimBillLineResponse[]
}

// ---- MED-12A: document-to-draft generation pipeline ----

export type MedicalDraftPreparationStatus = 'DOCUMENT_INTAKE' | 'GENERATION_PENDING' | 'GENERATED'
  | 'GENERATION_REQUIRES_REVIEW' | 'GENERATION_UNAVAILABLE' | 'MANUAL'

export type MedicalClaimDraftGenerationStatus = 'PENDING' | 'COMPLETED' | 'UNAVAILABLE' | 'FAILED'

export type MedicalClaimDraftGenerationLineDecisionType = 'ACCEPT' | 'EXCLUDE'
  | 'RECONCILE_KEEP_EXISTING' | 'RECONCILE_REPLACE' | 'RECONCILE_ADD_SEPARATE'

export interface MedicalClaimDraftGenerationLineResponse {
  id: number
  sourceDocumentId: number | null
  sourceDocumentType: MedicalClaimDocumentType | null
  sourcePageStart: number | null
  sourcePageEnd: number | null
  categoryHint: MedicalRateCategory | null
  itemName: string
  quantity: number | null
  unit: string | null
  unitAmount: number | null
  discountAmount: number | null
  taxAmount: number | null
  netAmount: number
  confidence: number | null
  warningCodes: string | null
  possibleDeposit: boolean
  requiresReview: boolean
  decisionStatus: MedicalClaimDraftGenerationLineDecisionType | null
  decisionCategory: MedicalRateCategory | null
  reviewConfirmed: boolean
  resultingBillLineId: number | null
}

export interface MedicalClaimDraftGenerationResponse {
  id: number
  runUuid: string
  status: MedicalClaimDraftGenerationStatus
  requestedByEmployeeCode: string
  requestedAt: string
  completedAt: string | null
  providerCode: string
  providerVersion: string | null
  documentCount: number
  warningCodes: string | null
  failureReason: string | null
  lines: MedicalClaimDraftGenerationLineResponse[]
}

export interface MedicalClaimDraftGenerationLineDecisionRequest {
  generationLineId: number
  decision: MedicalClaimDraftGenerationLineDecisionType
  category: MedicalRateCategory | null
  reviewConfirmed: boolean
  resolutionNote: string | null
}

export interface MedicalClaimDraftGenerationApplyRequest {
  decisions: MedicalClaimDraftGenerationLineDecisionRequest[]
}

export interface MedicalClaimSubmissionResponse {
  id: number
  claimId: number
  version: number
  submittedAt: string
  submittedByEmployeeCode: string
  totalClaimedAmount: number
}

// ---- MED-4: Admissibility ----

export interface MedicalClaimAdmissibilityLineResponse {
  id: number
  submissionLineId: number
  itemName: string
  matchedRateMasterId: number | null
  matchedRateMasterVersion: number | null
  claimedAmount: number
  ceilingAmount: number | null
  allowedAmount: number | null
  disallowedAmount: number | null
  status: MedicalAdmissibilityStatus
  reasonCode: string
  hrAllowedAmount: number | null
  hrDecisionReason: string | null
  hrDecidedByEmployeeCode: string | null
}

// ---- MED-5/6/7: shared action history ----

export interface MedicalClaimActionResponse {
  id: number
  actionType: MedicalClaimActionType
  actorEmployeeCode: string
  fromStatus: MedicalReimbursementClaimStatus | null
  toStatus: MedicalReimbursementClaimStatus | null
  actionReason: string | null
  actedAt: string
}

// ---- MED-5: Bill Section ----

export interface MedicalClaimBillSectionWorkspaceItem {
  id: number
  claimNumber: string
  employeeCode: string
  employeeName: string
  totalClaimedAmount: number
  status: MedicalReimbursementClaimStatus
  physicalBillStatus: MedicalPhysicalBillStatus
  submissionDate: string | null
  physicalBillCheckCompletedAt: string | null
}

export interface MedicalClaimBillSectionDetailResponse {
  id: number
  claimNumber: string
  employeeCode: string
  employeeName: string
  totalClaimedAmount: number
  totalAllowedAmount: number | null
  status: MedicalReimbursementClaimStatus
  physicalBillStatus: MedicalPhysicalBillStatus
  physicalBillStatusAt: string | null
  physicalBillStatusByEmployeeCode: string | null
  physicalBillRemarks: string | null
  physicalBillCheckCompletedAt: string | null
  admissibilityLines: MedicalClaimAdmissibilityLineResponse[]
  documents: MedicalClaimDocumentResponse[]
}

export interface MedicalClaimPhysicalReceiptRequest {
  decision: 'RECEIVED' | 'NOT_RECEIVED'
  remarks: string | null
}

export interface MedicalClaimLineOverrideRequest {
  hrAllowedAmount: number
  reason: string
}

export interface MedicalClaimReasonRequest {
  reason: string | null
}

// ---- MED-6: Finance ----

export interface MedicalClaimFinanceSanctionResponse {
  id: number
  claimId: number
  submissionVersion: number
  sanctionedByEmployeeCode: string
  sanctionedAt: string
  grossSanctionedAmount: number
  tdsAmount: number
  advanceAdjustmentAmount: number
  netPayableAmount: number
  remarks: string | null
}

export interface MedicalClaimFinanceDetailResponse {
  id: number
  claimNumber: string
  employeeCode: string
  employeeName: string
  totalClaimedAmount: number
  totalAllowedAmount: number | null
  status: MedicalReimbursementClaimStatus
  financeBillStatus: MedicalFinanceBillStatus
  financeExaminationNote: string | null
  financeReturnReason: string | null
  paymentReadyFromAuthorityGate: boolean
  admissibilityLines: MedicalClaimAdmissibilityLineResponse[]
  latestSanction: MedicalClaimFinanceSanctionResponse | null
}

export interface MedicalClaimSanctionRequest {
  grossSanctionedAmount: number
  tdsAmount: number | null
  advanceAdjustmentAmount: number | null
  remarks: string | null
}

// ---- MED-7: Director Finance / Managing Director authority gate ----

export interface MedicalClaimAuthorityDecisionResponse {
  id: number
  sanctionId: number
  decisionType: MedicalClaimAuthorityDecisionType
  authorityType: 'DIRECTOR' | 'HEAD_OF_ORGANISATION'
  decidingEmployeeCode: string
  remarks: string | null
  decidedAt: string
  cutoffCycleYear: number | null
  cutoffCycleMonth: number | null
}

// ---- MED-10: Dashboards ----

export interface MedicalClaimEmployeeDashboardResponse {
  draftCount: number
  submittedCount: number
  verifiedByHrCount: number
  approvedByFinanceCount: number
  rejectedCount: number
  paymentReadyCount: number
}

export interface MedicalClaimBillSectionDashboardResponse {
  pendingReceiptCount: number
  awaitingDecisionCount: number
  returnedByFinanceCount: number
}

export interface MedicalClaimFinanceDashboardResponse {
  pendingExaminationCount: number
  underExaminationCount: number
  returnedToBillSectionCount: number
}

export interface MedicalClaimDirectorFinanceDashboardResponse {
  awaitingConcurrenceCount: number
  awaitingClaimIds: number[]
}

export interface MedicalClaimManagingDirectorDashboardResponse {
  awaitingApprovalCount: number
  awaitingClaimIds: number[]
  currentCutoffCycleYear: number
  currentCutoffCycleMonth: number
  approvedInCurrentCycleCount: number
}
