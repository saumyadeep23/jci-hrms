package in.gov.jci.hrms.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/** Server-written metadata for new atomic CL/RH groups; legacy UUID pairs retain their original lifecycle. */
public final class CombinedLeaveGroup {
    private CombinedLeaveGroup() {}
    public static boolean managed(LeaveApplication a) { return a.getGroupApplicationId()!=null && a.getCategoryDetails()!=null && "CL_RH_PERIOD_V1".equals(a.getCategoryDetails().get("combinedWorkflow")); }
    public static Long leaderId(LeaveApplication a) { return managed(a) ? ((Number)a.getCategoryDetails().get("combinedLeaderId")).longValue() : a.getId(); }
    public static boolean leader(LeaveApplication a) { return !managed(a) || Objects.equals(a.getId(),leaderId(a)); }
    public static LocalDate start(LeaveApplication a) { return managed(a) ? LocalDate.parse((String)a.getCategoryDetails().get("combinedStart")) : a.getStartDate(); }
    public static LocalDate end(LeaveApplication a) { return managed(a) ? LocalDate.parse((String)a.getCategoryDetails().get("combinedEnd")) : a.getEndDate(); }
    public static BigDecimal days(LeaveApplication a) { return managed(a) ? new BigDecimal(a.getCategoryDetails().get("combinedDays").toString()) : a.getTotalDays(); }
    public static String code(LeaveApplication a) { return managed(a) ? "CL+RH" : a.getLeaveType().getCode(); }
}
