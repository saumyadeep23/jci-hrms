package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.Employee360Response;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

/** GET /api/employees/:id/360 - PIMS_SPEC.md's Employee 360 profile drawer, read from vw_jci_employee_master_360. */
@Service
public class Employee360Service {

    // The legacy 360 view still joins assignment_type='REGULAR'. Post Management
    // now stores SUBSTANTIVE; resolve the actual seat rather than employee RO fields.
    static final String PROFILE_SQL = """
            SELECT v.*, p.id AS assigned_post_id, p.post_code AS assigned_post_code,
                   p.title AS assigned_post_title, inc.assignment_type AS assigned_type,
                   inc.start_date AS assigned_start_date,
                   ro.ro_code AS assigned_ro_code, ro.ro_name AS assigned_ro_name,
                   dpc.dpc_code AS assigned_dpc_code, dpc.dpc_name AS assigned_dpc_name
            FROM vw_jci_employee_master_360 v
            LEFT JOIN post_incumbency inc ON inc.employee_id = v.employee_id
                 AND inc.assignment_type = 'SUBSTANTIVE' AND inc.is_active = true
                 AND inc.deleted_at IS NULL AND inc.start_date <= CURRENT_DATE
                 AND (inc.end_date IS NULL OR inc.end_date >= CURRENT_DATE)
            LEFT JOIN post_master p ON p.id = inc.post_id AND p.deleted_at IS NULL
            LEFT JOIN ro_master ro ON ro.id = p.ro_id
            LEFT JOIN dpc_master dpc ON dpc.id = p.dpc_id
            WHERE v.employee_id = ?
            """;

    private static final RowMapper<Employee360Response> MAPPER = Employee360Service::mapRow;

    private final JdbcTemplate jdbcTemplate;

    public Employee360Service(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Employee360Response getById(Long employeeId) {
        List<Employee360Response> results = jdbcTemplate.query(
                PROFILE_SQL, MAPPER, employeeId);
        if (results.isEmpty()) {
            throw new MasterDataNotFoundException("Employee", employeeId);
        }
        if (results.size() != 1) {
            throw new in.gov.jci.hrms.exception.BusinessRuleViolationException(
                    "Multiple current PIMS profiles or substantive post assignments exist for employee " + employeeId);
        }
        return results.get(0);
    }

    private static Employee360Response mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new Employee360Response(
                rs.getLong("employee_id"), rs.getString("cpf_ac_no"), rs.getString("employee_code"), rs.getString("full_name"),
                rs.getString("salutation"), toLocalDate(rs.getDate("date_of_birth")), (Integer) rs.getObject("age"),
                rs.getString("gender"), rs.getString("marital_status"), rs.getString("blood_group"), rs.getString("pan_number"),
                rs.getString("aadhaar_ref_number"), rs.getString("personal_email"), rs.getString("official_email"),
                rs.getString("personal_mobile"), rs.getString("official_mobile"), rs.getString("employment_status"),
                toLocalDate(rs.getDate("date_of_joining")), rs.getString("employment_category"), rs.getString("compensation_tier_summary"),
                rs.getBigDecimal("current_basic_pay"), rs.getBigDecimal("entry_basic_pay"), rs.getString("current_scale_code"),
                rs.getString("increment_cycle"), toLocalDate(rs.getDate("current_pay_effective_date")),
                rs.getBigDecimal("daily_wage_rate"), rs.getBigDecimal("fixed_lump_sum_monthly"),
                rs.getBigDecimal("monthly_ctc"), rs.getString("outsourced_vendor_name"),
                (Long) rs.getObject("assigned_post_id"), rs.getString("assigned_post_code"), rs.getString("assigned_post_title"),
                rs.getString("assigned_type"), toLocalDate(rs.getDate("assigned_start_date")),
                rs.getString("department_code"), rs.getString("department_name"), rs.getString("designation_code"),
                rs.getString("designation_title"), rs.getString("scale_grade"), rs.getString("assigned_ro_code"), rs.getString("assigned_ro_name"),
                rs.getString("assigned_dpc_code"), rs.getString("assigned_dpc_name"), rs.getString("active_bank_name"), rs.getString("active_bank_branch"),
                rs.getString("active_bank_account_no"), rs.getString("active_bank_ifsc"), rs.getString("bank_verification_status"),
                rs.getString("social_category"), (Boolean) rs.getObject("is_pwbd"), rs.getString("disability_type"),
                toLocalDate(rs.getDate("superannuation_date")), (Boolean) rs.getObject("is_board_director"),
                rs.getString("superannuation_calculation_basis"), rs.getString("pension_settlement_status"));
    }

    private static LocalDate toLocalDate(Date sqlDate) {
        return sqlDate != null ? sqlDate.toLocalDate() : null;
    }
}
