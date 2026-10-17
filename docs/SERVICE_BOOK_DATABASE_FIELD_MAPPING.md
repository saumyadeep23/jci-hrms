# JCI Service Book — Database Field Mapping

This mapping uses the current HRMS schema. A slash (`/`) separates fields that are combined to produce the Service Book value. `employee_id` is the join key unless stated otherwise. A blank database mapping means no current source exists.

## Cover and header identifiers

| Service Book field | Table and field(s) | Notes |
|---|---|---|
| Service Book No. | `employees.service_book_number` | |
| Employee Code | `employees.employee_code` | |
| Provident Fund No. | `employees.cpf_ac_no` | CPF account number. |
| Employee Full Name (Shri/Smt./Kumari) | `employees.salutation` / `employees.full_name` | `full_name` is generated from first, middle and last name. |
| Date of Birth | `employees.date_of_birth` | |
| Date of Joining | `employees.date_of_joining` | |
| Aadhaar Card No. | `employees.aadhaar_ref_number` | Stored masked/referenced value. |
| PAN Card No. | `employees.pan_number` | |
| Date of Retirement | `employee_superannuation_details.superannuation_date` | |
| Gratuity Send on |  | No matching date field. |
| Leave Salary Send on |  | No matching date field. |
| Remarks | `employee_service_book.remarks` | Only when a particular Service Book event is being shown; no header-level remarks field. |

## Personal particulars (Page 1)

| Service Book field | Table and field(s) | Notes |
|---|---|---|
| Full Name (in block letters) | `employees.full_name` | |
| Permanent Address (in full at Hometown) | `employee_addresses.address_line1`, `address_line2`, `post_office`, `police_station`, `city`, `district`, `state`, `pin_code` | Filter `address_type = 'PERMANENT'`. Hometown is not separately stored. |
| Father's Name and Address / husband's name | `employee_family_details.father_name` / `employee_family_details.spouse_name` | No parent/spouse address is stored. |
| Date of Birth | `employees.date_of_birth` | |
| Telephone No. | `employees.phone` | `official_mobile` may be used where an office number is intended. |
| Particulars of Caste/Tribe | `employee_social_profiles.social_category` | One social-profile row per employee. |
| Educational Qualification | `employee_qualifications.qualification_level`, `degree_title`, `specialization`, `board_university`, `institution_name`, `passing_year`, `division_class` | One-to-many qualification records. |
| Height by Measurement (Without Shoes) | `employees.height_feet` / `employees.height_inches` | Display as feet and inches. |
| Personal Mark of Identification | `employees.personal_mark_of_identification` | |
| Whether Medically Examined | `employee_documents` | Display a status/link when a relevant uploaded document is available. The current document category must identify it appropriately. |
| Whether Character & Antecedents Verified | `employee_documents` | Display a status/link when a relevant uploaded document is available. The current document category must identify it appropriately. |
| Left Hand Thumb & Finger Impressions |  | Not required. |
| Signature of the Employee with Date |  | Not required. |
| Signature and Designation of Head of Office / Attesting Officer | Approval audit: approving `employees.full_name` / `employees.designation_id` → designation master, approval timestamp, and `audit_logs.client_ip` or `employee_audit_logs.client_ip` | Use the audit row that corresponds to the approved record. |

## Further study / service-tenure ledger (Page 2)

| Column | Table and field(s) | Notes |
|---|---|---|
| 1. Name of Post and Scale of Pay | `post_incumbency.post_id` → `post_master.title`; `regular_pay_fixations.scale_code` | Join/choose the fixation effective for the posting date. |
| 2. Substantive or Officiating / Permanent or Temporary | `post_incumbency.assignment_type` | Covers substantive, additional charge, acting and look-after. Permanent/temporary is not separately stored. |
| 3. Pay in Substantive Post | `regular_pay_fixations.basic_pay` | Historical row selected by `effective_from`/`effective_to`. |
| 4. Additional Officiating Pay |  | No source field. |
| 5. Other Emoluments under “Pay” |  | No source field. |
| 6. Date of Appointment | `post_incumbency.start_date` | |
| 7. Signature of Employee |  | Not required. |
| 8. Attesting Officer signature/designation for cols. 1–7 | Approval audit: approving employee name/designation, timestamp and IP | Use the approval/audit record for the service-tenure item. |
| 9. Date of Termination of Appointment | `post_incumbency.end_date` | |
| 10. Reason of Termination | `employee_service_book.event_type` / `event_description` | Derived from related promotion/transfer/etc. event; no direct foreign-key link to an incumbency end. |
| 11. Attesting Officer signature for cols. 8–10 | Approval audit: approving employee name/designation, timestamp and IP | Use the approval/audit record for the service-tenure item. |
| 12. Nature and Duration of Leave Taken | `leave_applications.leave_type_id` → `leave_types.name`; `leave_applications.total_days` | Filter to approved/sanctioned leave within the posting tenure. |
| 13. Period of Leave (From / To) | `leave_applications.start_date` / `end_date` | |
| 14. Attesting Officer signature for cols. 12–13 | Approval audit: approving employee name/designation, timestamp and IP | For sanctioned leave, use its approval record and matching audit entry. |
| 15. Recorded Punishment or Reward | `employee_service_book.event_type`, `event_description`, `event_date` | Penalty event types are directly available; rewards are not explicitly modelled. |
| 16. Remarks | `employee_service_book.remarks` | Use the related Service Book event where present. |

## Record of postings (Pages 34–35)

| Service Book field | Table and field(s) | Notes |
|---|---|---|
| Place of Posting | `post_incumbency.post_id` → `post_master.ro_id` / `dpc_id` / `department_id` | Resolve the display name through the relevant office/department master. |
| Date From / To | `post_incumbency.start_date` / `end_date` | |
| No. and Date of the Order | `post_incumbency.order_reference` | Order date is not separately stored. |
| Remarks | `employee_service_book.remarks` | Derived only if a related transfer/posting event exists; otherwise blank. |

## Leave Travel Concession (Pages 38–39)

| Service Book field | Table and field(s) |
|---|---|
| Block Year |  |
| Period of Leave Availed for LTC |  |
| No. of Family Members who Enjoyed Concession |  |
| Amount of Reimbursement Made |  |
| Remarks |  |

No LTC table or field exists in the current database.

## Leave account (Pages 40–43)

| Service Book field/group | Table and field(s) | Notes |
|---|---|---|
| EL credit, deductions and balance ledger | `leave_ledger_entries.entry_date`, `delta_days`, `pre_balance`, `post_balance`, `description`, `source`; `leave_types.code` | Join by `leave_type_id`; filter code `EL`. |
| HPL credit, commuted leave, leave-not-due and balance ledger | `leave_ledger_entries.entry_date`, `delta_days`, `pre_balance`, `post_balance`, `description`, `source`; `leave_applications.commuted_category` | Join by `leave_type_id`; filter code `HPL`. The legacy sub-column split is not fully represented. |
| Current leave balance | `leave_balances.credited_days`, `used_days`, `reserved_days`, `buffer_days`, `reserved_buffer_days` | Join by `employee_id`, `leave_type_id`, and year. This is not a replacement for the detailed ledger. |
| Other kinds of leave taken (EOL / Study Leave) | `leave_applications.start_date`, `end_date`, `total_days`, `leave_type_id` → `leave_types.name` | Filter to leave types other than EL/HPL. |

The legacy half-yearly EL mechanics and the full 33-column statutory layout cannot be reproduced exactly from the current data model. Render it as a read-only view of the authoritative leave ledger; do not create a parallel leave balance.
