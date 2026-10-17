package in.gov.jci.hrms.dto;

import java.util.Map;

/** Aggregated HR summary for LTC reporting dashboard. */
public class LtcReportSummary {

    /** Count by LtcEntitlementStatus: AVAILABLE, RESERVED, CONSUMED, EXPIRED. */
    private Map<String, Long> entitlementByStatus;

    /** Count by LtcApplicationStatus across all applications. */
    private Map<String, Long> applicationByStatus;

    /** Applications requiring HR action: SUBMITTED + UNDER_SCRUTINY + RECOMMENDED. */
    private long pendingWorkflowCount;

    /** Withdrawal requests pending HR review. */
    private long pendingWithdrawalApprovals;

    /** Carry-forward entitlements currently AVAILABLE. */
    private long carryForwardAvailableCount;

    /** Carry-forward entitlements already EXPIRED. */
    private long carryForwardExpiredCount;

    /** Entitlements that expired without being used (non-carry-forward). */
    private long ordinaryExpiredCount;

    /** Service book handoff failures (FAILED status). */
    private long serviceBookHandoffFailures;

    /** TA/DA handoff records still in PENDING state (not yet acknowledged). */
    private long tadaHandoffPending;

    /** Count of applications by LTC type (HOME_TOWN / ANYWHERE_IN_INDIA / FRESH_RECRUIT_AIR). */
    private Map<String, Long> applicationByLtcType;

    /** Count of entitlements by block period (key = "YYYY-YYYY"). */
    private Map<String, Long> entitlementByBlock;

    public LtcReportSummary() {}

    public Map<String, Long> getEntitlementByStatus() { return entitlementByStatus; }
    public void setEntitlementByStatus(Map<String, Long> entitlementByStatus) { this.entitlementByStatus = entitlementByStatus; }

    public Map<String, Long> getApplicationByStatus() { return applicationByStatus; }
    public void setApplicationByStatus(Map<String, Long> applicationByStatus) { this.applicationByStatus = applicationByStatus; }

    public long getPendingWorkflowCount() { return pendingWorkflowCount; }
    public void setPendingWorkflowCount(long pendingWorkflowCount) { this.pendingWorkflowCount = pendingWorkflowCount; }

    public long getPendingWithdrawalApprovals() { return pendingWithdrawalApprovals; }
    public void setPendingWithdrawalApprovals(long pendingWithdrawalApprovals) { this.pendingWithdrawalApprovals = pendingWithdrawalApprovals; }

    public long getCarryForwardAvailableCount() { return carryForwardAvailableCount; }
    public void setCarryForwardAvailableCount(long carryForwardAvailableCount) { this.carryForwardAvailableCount = carryForwardAvailableCount; }

    public long getCarryForwardExpiredCount() { return carryForwardExpiredCount; }
    public void setCarryForwardExpiredCount(long carryForwardExpiredCount) { this.carryForwardExpiredCount = carryForwardExpiredCount; }

    public long getOrdinaryExpiredCount() { return ordinaryExpiredCount; }
    public void setOrdinaryExpiredCount(long ordinaryExpiredCount) { this.ordinaryExpiredCount = ordinaryExpiredCount; }

    public long getServiceBookHandoffFailures() { return serviceBookHandoffFailures; }
    public void setServiceBookHandoffFailures(long serviceBookHandoffFailures) { this.serviceBookHandoffFailures = serviceBookHandoffFailures; }

    public long getTadaHandoffPending() { return tadaHandoffPending; }
    public void setTadaHandoffPending(long tadaHandoffPending) { this.tadaHandoffPending = tadaHandoffPending; }

    public Map<String, Long> getApplicationByLtcType() { return applicationByLtcType; }
    public void setApplicationByLtcType(Map<String, Long> applicationByLtcType) { this.applicationByLtcType = applicationByLtcType; }

    public Map<String, Long> getEntitlementByBlock() { return entitlementByBlock; }
    public void setEntitlementByBlock(Map<String, Long> entitlementByBlock) { this.entitlementByBlock = entitlementByBlock; }
}
