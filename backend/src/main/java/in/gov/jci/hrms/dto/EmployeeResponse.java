package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.BloodGroup;
import in.gov.jci.hrms.entity.DepartmentalPurchaseCentre;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.EmploymentCategory;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.LanguageMaster;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.MinorityClassification;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.ReligionMaster;
import in.gov.jci.hrms.entity.Salutation;

import java.time.Instant;
import java.time.LocalDate;

public record EmployeeResponse(
        Long id,
        String employeeCode,
        String cpfAcNo,
        /** EPFO Universal Account Number - portable across employers, distinct from cpfAcNo. */
        String uanNo,
        Salutation salutation,
        String firstName,
        String middleName,
        String lastName,
        String fullName,
        Gender gender,
        LocalDate dateOfBirth,
        MaritalStatus maritalStatus,
        BloodGroup bloodGroup,
        String nationality,
        String motherTongue,
        String panNumber,
        /** Already masked ("XXXX-XXXX-1234") as stored - see EmployeeService. */
        String aadhaarRefNumber,
        String personalEmail,
        String officialEmail,
        String phone,
        String officialMobile,
        LocalDate dateOfJoining,
        Long departmentId,
        String departmentName,
        Long designationId,
        String designationTitle,
        Long roId,
        String roName,
        Long dpcId,
        String dpcName,
        Long payScaleId,
        String payScaleGrade,
        EmployeeStatus status,
        boolean geofenceExempted,
        /** "HEAD_OFFICE"/"REGIONAL_OFFICE" (no DPC posting) or the posted DPC's own "DPC"/"SUB_DPC" - computed, not stored. */
        String officeType,
        Instant createdAt,
        Instant updatedAt,
        /** Null unless the caller specifically asked for it (see EmployeeService.getById) - a list endpoint would otherwise N+1 query employee_employment_categories per row. Drives frontend gating like the ESS Sidebar's e-Service Book link (REGULAR only). */
        EmploymentCategory employmentCategory,
        /** Null unless the caller specifically asked for it (see EmployeeService.getById) - DB-trigger-maintained (fn_calculate_jci_superannuation_date, V31/V53), not stored on Employee itself; sourced from employee_superannuation_details. Plain ISO like every other date on this DTO - see GradeScaleMasterResponse's javadoc for why a multi-date DTO doesn't mix wire formats. */
        LocalDate superannuationDate,
        /** Null unless the caller resolved the employee's active SUBSTANTIVE post_incumbency row (see EmployeeService.resolveCurrentPost) - not stored on Employee itself, sourced from post_master via post_incumbency. Drives the Edit Employee "Sanctioned Post" pre-selection. */
        Long postId,
        String postCode,
        String postTitle,
        boolean isNpsEligible,
        boolean isEpsEligible,
        boolean isEpsHigherPensionEligible,
        String pranNumber,
        /**
         * PIMS Personal Particulars enhancement (V126) - restricted personnel
         * data (Spec Section 21-22, 43). Null on every row returned by
         * EmployeeService.list() (the broad Employee Directory) regardless of
         * whether the underlying employee actually has a value recorded -
         * see the includeRestrictedParticulars parameter below - and
         * populated only on a single-employee fetch (getById/create/update).
         * nationalMinorityClassification is always derived (never an
         * independently stored/editable minority flag - Spec Section 6).
         */
        Long religionId,
        String religionCode,
        String religionLabel,
        MinorityClassification nationalMinorityClassification,
        Integer heightFeet,
        Integer heightInches,
        Integer serviceBookNumber,
        Long motherLanguageId,
        String motherLanguageLabel,
        String personalMarkOfIdentification
) {
    public static EmployeeResponse from(Employee employee) {
        return from(employee, null, null, null, true);
    }

    public static EmployeeResponse from(Employee employee, EmploymentCategory employmentCategory, LocalDate superannuationDate) {
        return from(employee, employmentCategory, superannuationDate, null, true);
    }

    public static EmployeeResponse from(Employee employee, EmploymentCategory employmentCategory, LocalDate superannuationDate, PostMaster currentPost) {
        return from(employee, employmentCategory, superannuationDate, currentPost, true);
    }

    /**
     * includeRestrictedParticulars=false blanks Religion/derived minority
     * classification/Height/Service Book Number/Mother Language/Personal
     * Mark of Identification regardless of what's actually recorded - used
     * by EmployeeService.list() (Spec Section 21-22/43: this data must not
     * appear on the broad Employee Directory listing).
     */
    public static EmployeeResponse from(Employee employee, EmploymentCategory employmentCategory, LocalDate superannuationDate,
                                         PostMaster currentPost, boolean includeRestrictedParticulars) {
        RegionalOffice regionalOffice = employee.getRegionalOffice();
        DepartmentalPurchaseCentre dpc = employee.getDepartmentalPurchaseCentre();
        ReligionMaster religion = includeRestrictedParticulars ? employee.getReligion() : null;
        LanguageMaster motherLanguage = includeRestrictedParticulars ? employee.getMotherLanguage() : null;

        return new EmployeeResponse(
                employee.getId(),
                employee.getEmployeeCode(),
                employee.getCpfAcNo(),
                employee.getUanNo(),
                employee.getSalutation(),
                employee.getFirstName(),
                employee.getMiddleName(),
                employee.getLastName(),
                employee.getFullName(),
                employee.getGender(),
                employee.getDateOfBirth(),
                employee.getMaritalStatus(),
                employee.getBloodGroup(),
                employee.getNationality(),
                employee.getMotherTongue(),
                employee.getPanNumber(),
                employee.getAadhaarRefNumber(),
                employee.getPersonalEmail(),
                employee.getOfficialEmail(),
                employee.getPhone(),
                employee.getOfficialMobile(),
                employee.getDateOfJoining(),
                employee.getDepartment().getId(),
                employee.getDepartment().getName(),
                employee.getDesignation().getId(),
                employee.getDesignation().getTitle(),
                regionalOffice != null ? regionalOffice.getId() : null,
                regionalOffice != null ? regionalOffice.getName() : null,
                dpc != null ? dpc.getId() : null,
                dpc != null ? dpc.getName() : null,
                // payScaleId/payScaleGrade below are permanently null now - V60 dropped
                // employees.pay_scale_id/Employee.payScale entirely (the column was always empty in
                // practice; onboarding never collected pay_scale_master data - see V52's own comment).
                null,
                null,
                employee.getStatus(),
                employee.isGeofenceExempted(),
                resolveOfficeType(employee),
                employee.getCreatedAt(),
                employee.getUpdatedAt(),
                employmentCategory,
                superannuationDate,
                currentPost != null ? currentPost.getId() : null,
                currentPost != null ? currentPost.getPostCode() : null,
                currentPost != null ? currentPost.getTitle() : null,
                employee.isNpsEligible(),
                employee.isEpsEligible(),
                employee.isEpsHigherPensionEligible(),
                employee.getPranNumber(),
                includeRestrictedParticulars && religion != null ? religion.getId() : null,
                includeRestrictedParticulars && religion != null ? religion.getCode() : null,
                includeRestrictedParticulars && religion != null ? religion.getLabel() : null,
                includeRestrictedParticulars ? employee.deriveNationalMinorityClassification() : null,
                includeRestrictedParticulars ? employee.getHeightFeet() : null,
                includeRestrictedParticulars ? employee.getHeightInches() : null,
                includeRestrictedParticulars ? employee.getServiceBookNumber() : null,
                includeRestrictedParticulars && motherLanguage != null ? motherLanguage.getId() : null,
                includeRestrictedParticulars && motherLanguage != null ? motherLanguage.getLabel() : null,
                includeRestrictedParticulars ? employee.getPersonalMarkOfIdentification() : null
        );
    }

    /** VAPT remediation (RVAPT-H2/SEC-027): returns a copy with panNumber replaced - used to mask it for a viewer who isn't the employee themselves or an HR_ADMIN/HR_ADMIN_PERS reviewer (see RbacSecurity.mayViewUnmaskedEmployeePii). Every other field is unchanged. */
    public EmployeeResponse withPanNumber(String replacementPanNumber) {
        return new EmployeeResponse(id, employeeCode, cpfAcNo, uanNo, salutation, firstName, middleName, lastName, fullName,
                gender, dateOfBirth, maritalStatus, bloodGroup, nationality, motherTongue, replacementPanNumber, aadhaarRefNumber,
                personalEmail, officialEmail, phone, officialMobile, dateOfJoining, departmentId, departmentName, designationId,
                designationTitle, roId, roName, dpcId, dpcName, payScaleId, payScaleGrade, status, geofenceExempted, officeType,
                createdAt, updatedAt, employmentCategory, superannuationDate, postId, postCode, postTitle, isNpsEligible,
                isEpsEligible, isEpsHigherPensionEligible, pranNumber, religionId, religionCode, religionLabel,
                nationalMinorityClassification, heightFeet, heightInches, serviceBookNumber, motherLanguageId, motherLanguageLabel,
                personalMarkOfIdentification);
    }

    /**
     * DPC/SUB_DPC when posted to a DPC; otherwise whatever the posted RO
     * row's own officeType says (HEAD_OFFICE is itself an RO row - e.g. the
     * Kolkata "01" office - not a separate absence-of-RO state); null if
     * neither is set (an incompletely-onboarded record).
     */
    private static String resolveOfficeType(Employee employee) {
        if (employee.getDepartmentalPurchaseCentre() != null) {
            return employee.getDepartmentalPurchaseCentre().getDpcType().name();
        }
        if (employee.getRegionalOffice() != null) {
            return employee.getRegionalOffice().getOfficeType().name();
        }
        return null;
    }
}
