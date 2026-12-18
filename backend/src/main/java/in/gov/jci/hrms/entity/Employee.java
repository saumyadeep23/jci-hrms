package in.gov.jci.hrms.entity;

import in.gov.jci.hrms.audit.Auditable;
import in.gov.jci.hrms.audit.AuditableEntityListener;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * employee_code/personal_email/pan_number/cpf_ac_no/hrms_user_id
 * uniqueness is enforced by partial unique indexes (WHERE deleted_at IS
 * NULL) in the Flyway migrations, not table-level constraints - see the V2
 * and V27 migrations.
 *
 * present/permanent address and bank details have moved to normalized child
 * tables (EmployeeAddress, EmployeeBankAccount - PIMS_SPEC.md Steps 2 & 3).
 * The denormalized bank/present/permanent-address snapshot columns this
 * table used to carry (bank columns synced by a since-dropped trigger) were
 * themselves dropped in V51 - EmployeeAddress and EmployeeBankAccount are
 * now the only source of truth for that data; use EmployeeAddressRepository
 * and EmployeeBankAccountRepository directly rather than reading it off
 * this entity. cpf_ac_no (originally personnel_no, a DB-generated internal
 * code - see V56 migration) is each employee's real, HR-entered
 * Contributory Provident Fund account number and is client-supplied like
 * panNumber, not DB-generated.
 */
@Entity
@Table(name = "employees")
@SQLRestriction("deleted_at IS NULL")
@EntityListeners(AuditableEntityListener.class)
public class Employee implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "employee_code", nullable = false, length = 50)
    private String employeeCode;

    @Column(name = "external_officer", nullable = false)
    private boolean externalOfficer;
    @Column(name = "external_charge_closed", nullable = false)
    private boolean externalChargeClosed;
    @Column(name = "parent_organisation", length = 255)
    private String parentOrganisation;
    @Column(name = "parent_designation", length = 255)
    private String parentDesignation;
    @Column(name = "external_order_reference", length = 150)
    private String externalOrderReference;
    @Column(name = "external_order_document", length = 500)
    private String externalOrderDocument;
    @Column(name = "external_charge_from")
    private LocalDate externalChargeFrom;
    @Column(name = "external_charge_to")
    private LocalDate externalChargeTo;
    @Column(name = "external_reimbursement_until")
    private LocalDate externalReimbursementUntil;
    @Column(name = "verified_external_email", length = 255)
    private String verifiedExternalEmail;
    @Column(name = "external_email_verified_by", length = 255)
    private String externalEmailVerifiedBy;
    @Column(name = "external_email_verified_at")
    private Instant externalEmailVerifiedAt;
    @Column(name = "external_tada_scale_code", length = 50)
    private String externalTadaScaleCode;

    @Column(name = "cpf_ac_no", length = 20)
    private String cpfAcNo;

    /** GENUINE, or TEST_FIXTURE for an automated-test fixture quarantined by the controlled maintenance script (V116). Read-only for the application. */
    @Column(name = "data_classification", nullable = false, insertable = false, updatable = false)
    private String dataClassification = "GENUINE";

    @Column(name = "hrms_user_id", length = 50)
    private String hrmsUserId;

    @Convert(converter = SalutationConverter.class)
    @Column(name = "salutation", nullable = false, length = 10)
    private Salutation salutation;

    @Column(name = "first_name", nullable = false, length = 100)
    private String firstName;

    @Column(name = "middle_name", length = 100)
    private String middleName;

    /** Optional since V146 (some people have no surname); a blank value is stored as NULL. */
    @Column(name = "last_name", length = 100)
    private String lastName;

    @Column(name = "full_name", insertable = false, updatable = false, length = 255)
    private String fullName;

    @Column(name = "name_in_regional_lang", length = 255)
    private String nameInRegionalLang;

    @Column(name = "previous_name", length = 255)
    private String previousName;

    @Column(name = "photo_url", length = 500)
    private String photoUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "gender", nullable = false, length = 20)
    private Gender gender;

    @Column(name = "date_of_birth", nullable = false)
    private LocalDate dateOfBirth;

    @Enumerated(EnumType.STRING)
    @Column(name = "marital_status", nullable = false, length = 20)
    private MaritalStatus maritalStatus;

    @Convert(converter = BloodGroupConverter.class)
    @Column(name = "blood_group", length = 10)
    private BloodGroup bloodGroup;

    @Column(name = "nationality", nullable = false, length = 50)
    private String nationality = "Indian";

    @Column(name = "mother_tongue", length = 50)
    private String motherTongue;

    @Column(name = "pan_number", nullable = false, length = 10)
    private String panNumber;

    /** Stored masked, e.g. "XXXX-XXXX-1234" - see EmployeeService/onboarding finalize for the masking logic. */
    @Column(name = "aadhaar_ref_number", length = 20)
    private String aadhaarRefNumber;

    @Column(name = "personal_email", nullable = false, length = 255)
    private String personalEmail;

    @Column(name = "official_email", length = 255)
    private String officialEmail;

    @Column(name = "phone", nullable = false, length = 20)
    private String phone;

    @Column(name = "official_mobile", length = 20)
    private String officialMobile;

    @Column(name = "date_of_joining", nullable = false)
    private LocalDate dateOfJoining;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "department_id", nullable = false)
    private Department department;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "designation_id", nullable = false)
    private Designation designation;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ro_id")
    private RegionalOffice regionalOffice;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "dpc_id")
    private DepartmentalPurchaseCentre departmentalPurchaseCentre;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private EmployeeStatus status = EmployeeStatus.ACTIVE;

    @Column(name = "is_geofence_exempted", nullable = false)
    private boolean geofenceExempted = false;

    /**
     * V55 (dual pension schemes): every REGULAR employee participates in the
     * CPSE Defined Contribution (NPS) scheme by default; EPS-95 (EPFO) only
     * applies to employees migrated from an EPS-covered past employment, and
     * higher-pension-on-actual-wages is itself only meaningful when EPS
     * applies at all - epsHigherPensionEligible is force-cleared to false
     * whenever epsEligible is false (see EmployeeService.applyOptionalFields
     * and the ck_employees_eps_higher_pension_requires_eps DB constraint).
     * Not yet consumed by PayrollComputationService.computeEpfEps(), which
     * still applies the standard EPS 15,000 ceiling uniformly - wiring these
     * flags into actual EPS/NPS contribution computation is a separate,
     * payroll-engine change.
     */
    @Column(name = "is_nps_eligible", nullable = false)
    private boolean npsEligible = true;

    @Column(name = "is_eps_eligible", nullable = false)
    private boolean epsEligible = false;

    @Column(name = "is_eps_higher_pension_eligible", nullable = false)
    private boolean epsHigherPensionEligible = false;

    /** NPS Permanent Retirement Account Number (12 digits) - only meaningful when npsEligible. */
    @Column(name = "pran_number", length = 12)
    private String pranNumber;

    /** EPFO Universal Account Number (12 digits) - portable across employers, distinct from cpfAcNo (this Trust's own internal PF ledger number). Optional. */
    @Column(name = "uan_no", length = 20)
    private String uanNo;

    /** Prior-employer qualifying service (for pension/gratuity) recognized via an incoming fund transfer - incremented by IncomingFundTransferService.verifyAndCreditTrustLedger() from EmployeeIncomingFundTransfer.pastQualifyingServiceDays, never set directly. */
    @Column(name = "prior_qualifying_service_days", nullable = false)
    private int priorQualifyingServiceDays = 0;

    /**
     * Kept in sync by EmployeeVehicleAllotmentService, not settable directly - true while any
     * ACTIVE vehicle allotment exists for this employee, suppressing Transport Allowance (Head 10).
     */
    @Column(name = "has_office_car", nullable = false)
    private boolean officeCarProvided = false;

    /**
     * PIMS Personal Particulars enhancement (V126). National Religious
     * Minority classification is never stored here - it is always derived
     * from religion.getMinorityClassification() via
     * deriveNationalMinorityClassification() below, so an inconsistent state
     * (e.g. Religion=Muslim, Minority=No) is structurally impossible through
     * this entity. Independent of socialCategory (EmployeeSocialProfile) -
     * see that entity's javadoc.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "religion_id")
    private ReligionMaster religion;

    /** Feet/Inches business representation (Spec Section 8-10) - both null or both set, enforced by ck_employees_height_feet_inches_together. Null means "Not Recorded", never fabricated for legacy employees. */
    @Column(name = "height_feet")
    private Integer heightFeet;

    /** 0-11, enforced by ck_employees_height_inches_range. */
    @Column(name = "height_inches")
    private Integer heightInches;

    /**
     * Physical Service Book register number - distinct from employeeCode,
     * cpfAcNo and uanNo (Spec Section 11-14). Unique when present
     * (uq_employees_service_book_number, partial on non-deleted rows); null
     * is the expected state for an employee whose physical Service Book
     * number hasn't been taken on yet. Editable only via the existing
     * HR_ADMIN-only EmployeeController.update() - no ESS self-edit path
     * touches this field.
     */
    @Column(name = "service_book_number")
    private Integer serviceBookNumber;

    /**
     * Controlled Mother Language (the 22 Eighth Schedule languages, Spec
     * Section 15-18) - distinct from the pre-existing free-text motherTongue
     * above (V27). Never inferred from religion/state/address; null means
     * "Not Recorded".
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "mother_language_id")
    private LanguageMaster motherLanguage;

    /** Restricted personnel data (Spec Section 19-22) - see EmployeeResponse's includeRestrictedParticulars gating before exposing this on any broad/list projection. */
    @Column(name = "personal_mark_of_identification", length = 255)
    private String personalMarkOfIdentification;

    /** PIMS Core field consumed (not owned) by LTC eligibility. Null means LTC falls back to permanent address. */
    @Column(name = "ltc_home_town", length = 255)
    private String ltcHomeTown;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected Employee() {
    }

    public Employee(String employeeCode, Salutation salutation, String firstName, String lastName, Gender gender,
                     LocalDate dateOfBirth, MaritalStatus maritalStatus, String panNumber, String cpfAcNo, String personalEmail,
                     String phone, LocalDate dateOfJoining, Department department, Designation designation) {
        this.employeeCode = employeeCode;
        this.salutation = salutation;
        this.firstName = firstName;
        this.lastName = lastName;
        this.gender = gender;
        this.dateOfBirth = dateOfBirth;
        this.maritalStatus = maritalStatus;
        this.panNumber = panNumber;
        this.cpfAcNo = cpfAcNo;
        this.personalEmail = personalEmail;
        this.phone = phone;
        this.dateOfJoining = dateOfJoining;
        this.department = department;
        this.designation = designation;
    }

    /**
     * Convenience overload matching this entity's pre-PIMS_SPEC.md shape -
     * exists solely so the many unit-test fixtures across unrelated domains
     * (Leave, Payroll, Loans, Attendance, APAR...) that only need "some
     * valid Employee" don't all need touching for fields those tests never
     * exercise. Never used by application code - EmployeeService/
     * EmployeeOnboardingService always go through the full constructor above.
     */
    public Employee(String employeeCode, String firstName, String lastName, String personalEmail,
                     LocalDate dateOfJoining, Department department, Designation designation) {
        this(employeeCode, Salutation.MR, firstName, lastName, Gender.MALE, LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE,
                "ABCDE1234F", "CPF00001", personalEmail, "9999999999", dateOfJoining, department, designation);
    }

    public Long getId() {
        return id;
    }

    public boolean isExternalOfficer() { return externalOfficer; }
    public boolean isExternalChargeClosed() { return externalChargeClosed; }
    public String getParentOrganisation() { return parentOrganisation; }
    public String getParentDesignation() { return parentDesignation; }
    public String getExternalOrderReference() { return externalOrderReference; }
    public String getExternalOrderDocument() { return externalOrderDocument; }
    public LocalDate getExternalChargeFrom() { return externalChargeFrom; }
    public LocalDate getExternalChargeTo() { return externalChargeTo; }
    public LocalDate getExternalReimbursementUntil() { return externalReimbursementUntil; }
    public String getExternalTadaScaleCode() { return externalTadaScaleCode; }
    public boolean isVerifiedExternalOfficialEmail(String email) {
        return externalOfficer && externalEmailVerifiedAt != null && email != null
                && verifiedExternalEmail != null && verifiedExternalEmail.equalsIgnoreCase(email.trim());
    }
    public boolean hasActiveExternalCharge(LocalDate on) {
        return !externalOfficer || (!externalChargeClosed && status == EmployeeStatus.ACTIVE && externalChargeFrom != null
                && !on.isBefore(externalChargeFrom) && (externalChargeTo == null || !on.isAfter(externalChargeTo)));
    }
    public boolean hasExternalReimbursementAccess(LocalDate on) {
        return hasActiveExternalCharge(on) || (externalOfficer && externalReimbursementUntil != null
                && !on.isAfter(externalReimbursementUntil) && !on.isBefore(externalChargeFrom));
    }
    public void configureExternalOfficer(String organisation, String designation, String order, String document,
                                         LocalDate from, LocalDate to, String tadaScale, String verifiedEmail, String verifiedBy) {
        externalOfficer = true;
        externalChargeClosed = false;
        parentOrganisation = organisation;
        parentDesignation = designation;
        externalOrderReference = order;
        externalOrderDocument = document;
        externalChargeFrom = from;
        externalChargeTo = to;
        externalReimbursementUntil = null;
        externalTadaScaleCode = tadaScale;
        verifiedExternalEmail = verifiedEmail;
        externalEmailVerifiedBy = verifiedBy;
        externalEmailVerifiedAt = verifiedEmail == null ? null : Instant.now();
        npsEligible = false;
        epsEligible = false;
        epsHigherPensionEligible = false;
        cpfAcNo = null;
    }
    public void endExternalCharge(LocalDate end, LocalDate reimbursementUntil) {
        externalChargeClosed = true;
        externalChargeTo = end;
        externalReimbursementUntil = reimbursementUntil;
    }

    public String getDataClassification() {
        return dataClassification;
    }

    public String getEmployeeCode() {
        return employeeCode;
    }

    public void setEmployeeCode(String employeeCode) {
        this.employeeCode = employeeCode;
    }

    public String getCpfAcNo() {
        return cpfAcNo;
    }

    public void setCpfAcNo(String cpfAcNo) {
        this.cpfAcNo = cpfAcNo;
    }

    public String getHrmsUserId() {
        return hrmsUserId;
    }

    public void setHrmsUserId(String hrmsUserId) {
        this.hrmsUserId = hrmsUserId;
    }

    public Salutation getSalutation() {
        return salutation;
    }

    public void setSalutation(Salutation salutation) {
        this.salutation = salutation;
    }

    public String getFirstName() {
        return firstName;
    }

    public void setFirstName(String firstName) {
        this.firstName = firstName;
    }

    public String getMiddleName() {
        return middleName;
    }

    public void setMiddleName(String middleName) {
        this.middleName = middleName;
    }

    public String getLastName() {
        return lastName;
    }

    public void setLastName(String lastName) {
        this.lastName = lastName;
    }

    /**
     * "First Last" (no middle name) exactly as reports and payroll extracts have always printed it, but without the literal
     * "null" when the (optional) last name is absent.
     */
    public String firstAndLastName() {
        String first = firstName == null ? "" : firstName.trim();
        String last = lastName == null ? "" : lastName.trim();
        return last.isEmpty() ? first : first + " " + last;
    }

    /**
     * "First [Middle] [Last]" with blank parts omitted - safe to print when the (optional) middle or last name is absent,
     * unlike {@code getFirstName() + " " + getLastName()}, which would print "null". Computed here rather than read from
     * the DB-maintained full_name so it is also correct for an entity that has not been reloaded since it was written.
     */
    public String displayName() {
        StringBuilder name = new StringBuilder();
        for (String part : new String[] {firstName, middleName, lastName}) {
            if (part != null && !part.isBlank()) {
                if (name.length() > 0) name.append(' ');
                name.append(part.trim());
            }
        }
        return name.toString();
    }

    public String getFullName() {
        // full_name is retained for database/search compatibility, but older rows predate the
        // null-safe V146 trigger.  Never expose a stale literal "null" through an API response.
        return displayName();
    }

    public String getNameInRegionalLang() {
        return nameInRegionalLang;
    }

    public void setNameInRegionalLang(String nameInRegionalLang) {
        this.nameInRegionalLang = nameInRegionalLang;
    }

    public String getPreviousName() {
        return previousName;
    }

    public void setPreviousName(String previousName) {
        this.previousName = previousName;
    }

    public String getPhotoUrl() {
        return photoUrl;
    }

    public void setPhotoUrl(String photoUrl) {
        this.photoUrl = photoUrl;
    }

    public Gender getGender() {
        return gender;
    }

    public void setGender(Gender gender) {
        this.gender = gender;
    }

    public LocalDate getDateOfBirth() {
        return dateOfBirth;
    }

    public void setDateOfBirth(LocalDate dateOfBirth) {
        this.dateOfBirth = dateOfBirth;
    }

    public MaritalStatus getMaritalStatus() {
        return maritalStatus;
    }

    public void setMaritalStatus(MaritalStatus maritalStatus) {
        this.maritalStatus = maritalStatus;
    }

    public BloodGroup getBloodGroup() {
        return bloodGroup;
    }

    public void setBloodGroup(BloodGroup bloodGroup) {
        this.bloodGroup = bloodGroup;
    }

    public String getNationality() {
        return nationality;
    }

    public void setNationality(String nationality) {
        this.nationality = nationality;
    }

    public String getMotherTongue() {
        return motherTongue;
    }

    public void setMotherTongue(String motherTongue) {
        this.motherTongue = motherTongue;
    }

    public String getPanNumber() {
        return panNumber;
    }

    public void setPanNumber(String panNumber) {
        this.panNumber = panNumber;
    }

    public String getAadhaarRefNumber() {
        return aadhaarRefNumber;
    }

    public void setAadhaarRefNumber(String aadhaarRefNumber) {
        this.aadhaarRefNumber = aadhaarRefNumber;
    }

    public String getPersonalEmail() {
        return personalEmail;
    }

    public void setPersonalEmail(String personalEmail) {
        this.personalEmail = personalEmail;
    }

    public String getOfficialEmail() {
        return officialEmail;
    }

    public void setOfficialEmail(String officialEmail) {
        this.officialEmail = officialEmail;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getOfficialMobile() {
        return officialMobile;
    }

    public void setOfficialMobile(String officialMobile) {
        this.officialMobile = officialMobile;
    }

    public LocalDate getDateOfJoining() {
        return dateOfJoining;
    }

    public void setDateOfJoining(LocalDate dateOfJoining) {
        this.dateOfJoining = dateOfJoining;
    }

    public Department getDepartment() {
        return department;
    }

    public void setDepartment(Department department) {
        this.department = department;
    }

    public Designation getDesignation() {
        return designation;
    }

    public void setDesignation(Designation designation) {
        this.designation = designation;
    }

    public RegionalOffice getRegionalOffice() {
        return regionalOffice;
    }

    public void setRegionalOffice(RegionalOffice regionalOffice) {
        this.regionalOffice = regionalOffice;
    }

    public DepartmentalPurchaseCentre getDepartmentalPurchaseCentre() {
        return departmentalPurchaseCentre;
    }

    public void setDepartmentalPurchaseCentre(DepartmentalPurchaseCentre departmentalPurchaseCentre) {
        this.departmentalPurchaseCentre = departmentalPurchaseCentre;
    }

    public EmployeeStatus getStatus() {
        return status;
    }

    public void setStatus(EmployeeStatus status) {
        this.status = status;
    }

    public boolean isGeofenceExempted() {
        return geofenceExempted;
    }

    public void setGeofenceExempted(boolean geofenceExempted) {
        this.geofenceExempted = geofenceExempted;
    }

    public boolean isNpsEligible() {
        return npsEligible;
    }

    public void setNpsEligible(boolean npsEligible) {
        this.npsEligible = npsEligible;
    }

    public boolean isOfficeCarProvided() {
        return officeCarProvided;
    }

    public void setOfficeCarProvided(boolean officeCarProvided) {
        this.officeCarProvided = officeCarProvided;
    }

    public boolean isEpsEligible() {
        return epsEligible;
    }

    public void setEpsEligible(boolean epsEligible) {
        this.epsEligible = epsEligible;
    }

    public boolean isEpsHigherPensionEligible() {
        return epsHigherPensionEligible;
    }

    public void setEpsHigherPensionEligible(boolean epsHigherPensionEligible) {
        this.epsHigherPensionEligible = epsHigherPensionEligible;
    }

    public String getPranNumber() {
        return pranNumber;
    }

    public void setPranNumber(String pranNumber) {
        this.pranNumber = pranNumber;
    }

    public String getUanNo() {
        return uanNo;
    }

    public void setUanNo(String uanNo) {
        this.uanNo = uanNo;
    }

    public int getPriorQualifyingServiceDays() {
        return priorQualifyingServiceDays;
    }

    public void setPriorQualifyingServiceDays(int priorQualifyingServiceDays) {
        this.priorQualifyingServiceDays = priorQualifyingServiceDays;
    }

    public ReligionMaster getReligion() {
        return religion;
    }

    public void setReligion(ReligionMaster religion) {
        this.religion = religion;
    }

    /** Never NON_MINORITY for an unset/OTHER/UNDISCLOSED religion - see MinorityClassification's javadoc. */
    public MinorityClassification deriveNationalMinorityClassification() {
        return religion != null ? religion.getMinorityClassification() : MinorityClassification.NOT_DETERMINABLE;
    }

    public Integer getHeightFeet() {
        return heightFeet;
    }

    public void setHeightFeet(Integer heightFeet) {
        this.heightFeet = heightFeet;
    }

    public Integer getHeightInches() {
        return heightInches;
    }

    public void setHeightInches(Integer heightInches) {
        this.heightInches = heightInches;
    }

    public Integer getServiceBookNumber() {
        return serviceBookNumber;
    }

    public void setServiceBookNumber(Integer serviceBookNumber) {
        this.serviceBookNumber = serviceBookNumber;
    }

    public LanguageMaster getMotherLanguage() {
        return motherLanguage;
    }

    public void setMotherLanguage(LanguageMaster motherLanguage) {
        this.motherLanguage = motherLanguage;
    }

    public String getPersonalMarkOfIdentification() {
        return personalMarkOfIdentification;
    }

    public void setPersonalMarkOfIdentification(String personalMarkOfIdentification) {
        this.personalMarkOfIdentification = personalMarkOfIdentification;
    }

    public String getLtcHomeTown() { return ltcHomeTown; }
    public void setLtcHomeTown(String ltcHomeTown) { this.ltcHomeTown = ltcHomeTown; }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public void setDeletedAt(Instant deletedAt) {
        this.deletedAt = deletedAt;
    }

    @Override
    public String auditEntityName() {
        return "Employee";
    }

    @Override
    public Long auditEntityId() {
        return id;
    }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("employeeCode", employeeCode);
        snapshot.put("externalOfficer", externalOfficer);
        snapshot.put("externalChargeClosed", externalChargeClosed);
        snapshot.put("externalOrderDocument", externalOrderDocument);
        snapshot.put("externalTadaScaleCode", externalTadaScaleCode);
        snapshot.put("parentOrganisation", parentOrganisation);
        snapshot.put("externalOrderReference", externalOrderReference);
        snapshot.put("externalChargeFrom", externalChargeFrom);
        snapshot.put("externalChargeTo", externalChargeTo);
        snapshot.put("externalReimbursementUntil", externalReimbursementUntil);
        snapshot.put("verifiedExternalEmail", verifiedExternalEmail);
        snapshot.put("externalEmailVerifiedBy", externalEmailVerifiedBy);
        snapshot.put("firstName", firstName);
        snapshot.put("lastName", lastName);
        snapshot.put("personalEmail", personalEmail);
        snapshot.put("phone", phone);
        snapshot.put("dateOfBirth", dateOfBirth);
        snapshot.put("dateOfJoining", dateOfJoining);
        snapshot.put("departmentId", department != null ? department.getId() : null);
        snapshot.put("designationId", designation != null ? designation.getId() : null);
        snapshot.put("roId", regionalOffice != null ? regionalOffice.getId() : null);
        snapshot.put("dpcId", departmentalPurchaseCentre != null ? departmentalPurchaseCentre.getId() : null);
        snapshot.put("status", status);
        snapshot.put("geofenceExempted", geofenceExempted);
        snapshot.put("npsEligible", npsEligible);
        snapshot.put("officeCarProvided", officeCarProvided);
        snapshot.put("epsEligible", epsEligible);
        snapshot.put("epsHigherPensionEligible", epsHigherPensionEligible);
        snapshot.put("pranNumber", pranNumber);
        snapshot.put("uanNo", uanNo);
        snapshot.put("priorQualifyingServiceDays", priorQualifyingServiceDays);
        snapshot.put("religionId", religion != null ? religion.getId() : null);
        snapshot.put("heightFeet", heightFeet);
        snapshot.put("heightInches", heightInches);
        snapshot.put("serviceBookNumber", serviceBookNumber);
        snapshot.put("motherLanguageId", motherLanguage != null ? motherLanguage.getId() : null);
        snapshot.put("personalMarkOfIdentification", personalMarkOfIdentification);
        snapshot.put("deletedAt", deletedAt);
        return snapshot;
    }
}
