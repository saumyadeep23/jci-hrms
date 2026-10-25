package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.dto.RoleCatalogueItemResponse;
import in.gov.jci.hrms.dto.UserAccessResponse;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class RbacReadModelService {
    private final JdbcTemplate jdbc;
    public RbacReadModelService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<RoleCatalogueItemResponse> catalogue() {
        return jdbc.query("select code, description, financial_authority from roles order by code", (rs, row) -> {
            String code = rs.getString("code");
            List<String> permissions = jdbc.queryForList("select permission_code from role_permissions where role_code = ? order by permission_code", String.class, code);
            return new RoleCatalogueItemResponse(code, rs.getString("description"), rs.getBoolean("financial_authority"),
                    List.of("SELF", "OFFICE", "REGION", "HO", "ALL_JCI"), permissions);
        });
    }

    public UserAccessResponse access(Long userId) {
        return jdbc.query("select au.id, e.id employee_id, e.employee_code, concat(e.first_name, ' ', e.last_name) employee_name, d.title designation, e.official_email, au.status, au.failed_login_attempts, au.locked_at from application_users au join employees e on e.id=au.employee_id join designations d on d.id=e.designation_id where au.id=?", rs -> {
            if (!rs.next()) throw new MasterDataNotFoundException("Application User", userId);
            List<UserAccessResponse.RoleAccess> roles = jdbc.query("select ura.id, ura.role_code, r.description, ura.scope_type, ura.scope_value from user_role_assignments ura join roles r on r.code=ura.role_code where ura.user_id=? and ura.revoked_at is null order by ura.role_code", (roleRs, row) -> new UserAccessResponse.RoleAccess(roleRs.getLong(1), roleRs.getString(2), roleRs.getString(3), roleRs.getString(4), roleRs.getObject(5, Long.class)), userId);
            List<String> permissions = jdbc.queryForList("select distinct rp.permission_code from user_role_assignments ura join role_permissions rp on rp.role_code=ura.role_code where ura.user_id=? and ura.revoked_at is null order by rp.permission_code", String.class, userId);
            UserAccessResponse.ActiveSessionSummary activeSession = jdbc.query(
                    "select ip_address, user_agent, issued_at, last_activity_at, expires_at from auth_sessions where user_id=? and status='ACTIVE'",
                    sessionRs -> sessionRs.next() ? new UserAccessResponse.ActiveSessionSummary(
                            sessionRs.getString("ip_address"), sessionRs.getString("user_agent"),
                            sessionRs.getTimestamp("issued_at").toInstant(), sessionRs.getTimestamp("last_activity_at").toInstant(),
                            sessionRs.getTimestamp("expires_at").toInstant()) : null,
                    userId);
            java.sql.Timestamp lockedAt = rs.getTimestamp("locked_at");
            return new UserAccessResponse(rs.getLong("id"), rs.getLong("employee_id"), rs.getString("employee_code"), rs.getString("employee_name"),
                    rs.getString("designation"), rs.getString("official_email"), rs.getString("status"),
                    rs.getInt("failed_login_attempts"), lockedAt == null ? null : lockedAt.toInstant(),
                    roles, permissions, activeSession);
        }, userId);
    }
}
