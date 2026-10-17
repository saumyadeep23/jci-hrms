package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.EstablishmentAnalyticsResponse;
import in.gov.jci.hrms.dto.EstablishmentAnalyticsResponse.AnalyticsDiagnostic;
import in.gov.jci.hrms.dto.EstablishmentAnalyticsResponse.PromotionSummary;
import in.gov.jci.hrms.dto.EstablishmentAnalyticsResponse.RecruitmentSummary;
import in.gov.jci.hrms.dto.EstablishmentAnalyticsResponse.SeparationSummary;
import in.gov.jci.hrms.dto.EstablishmentAnalyticsResponse.StockSummary;
import in.gov.jci.hrms.dto.WorkforceForecastResponse;
import in.gov.jci.hrms.dto.WorkforcePlanningResponse;
import in.gov.jci.hrms.entity.RpPromotionOrderStatus;
import in.gov.jci.hrms.entity.WorkforceSeparationStatus;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.RpPromotionOrderRepository;
import in.gov.jci.hrms.repository.WorkforceSeparationRequestRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Release 14 — read-only unified establishment analytics.
 * Reuses WorkforcePlanningService for authoritative stock counts; overlays workflow domain counts
 * from recruitment (JdbcTemplate, same pattern as RecruitmentService), promotion and separation repos.
 * No writes; no access logging beyond the standard Spring Security audit trail.
 */
@Service
@Transactional(readOnly = true)
public class IntegratedEstablishmentAnalyticsService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final WorkforcePlanningService planningService;
    private final RpPromotionOrderRepository promotionOrders;
    private final WorkforceSeparationRequestRepository separationRequests;
    private final PostMasterRepository postMasterRepository;
    private final PostIncumbencyRepository incumbencyRepository;
    private final JdbcTemplate jdbc;

    public IntegratedEstablishmentAnalyticsService(
            WorkforcePlanningService planningService,
            RpPromotionOrderRepository promotionOrders,
            WorkforceSeparationRequestRepository separationRequests,
            PostMasterRepository postMasterRepository,
            PostIncumbencyRepository incumbencyRepository,
            JdbcTemplate jdbc) {
        this.planningService = planningService;
        this.promotionOrders = promotionOrders;
        this.separationRequests = separationRequests;
        this.postMasterRepository = postMasterRepository;
        this.incumbencyRepository = incumbencyRepository;
        this.jdbc = jdbc;
    }

    public EstablishmentAnalyticsResponse analytics(LocalDate businessDate, int forecastDays, Long groupId) {
        LocalDate on = businessDate != null ? businessDate : LocalDate.now(IST);
        LocalDate forecastTo = on.plusDays(forecastDays > 0 ? forecastDays : 90);

        // --- authoritative stock from Release 12 ---
        WorkforcePlanningResponse position = planningService.position(on);
        List<WorkforcePlanningResponse.Group> groups = groupId == null ? position.groups()
                : position.groups().stream().filter(g -> g.groupId().equals(groupId)).toList();

        StockSummary stock = aggregateStock(groups);

        // --- forecast from Release 12 ---
        WorkforceForecastResponse forecast;
        try {
            forecast = planningService.forecast(on, forecastTo);
        } catch (Exception e) {
            forecast = new WorkforceForecastResponse(on, forecastTo, List.of(),
                    List.of("FORECAST_UNAVAILABLE:" + e.getMessage()));
        }

        // --- recruitment workflow counts (JdbcTemplate — same pattern as RecruitmentService) ---
        RecruitmentSummary recruitment = recruitmentSummary();

        // --- promotion workflow counts ---
        PromotionSummary promotions = promotionSummary();

        // --- separation workflow counts ---
        SeparationSummary separations = separationSummary();

        // --- anomaly diagnostics ---
        List<AnalyticsDiagnostic> diagnostics = new ArrayList<>(position.diagnostics().stream()
                .map(d -> new AnalyticsDiagnostic(d, null, d)).toList());
        diagnostics.addAll(detectAnomalies());

        return new EstablishmentAnalyticsResponse(
                on, Instant.now(), stock, groups,
                recruitment, promotions, separations, forecast,
                diagnostics, metaDefinitions()
        );
    }

    // ---- stock aggregation --------------------------------------------------------

    private StockSummary aggregateStock(List<WorkforcePlanningResponse.Group> groups) {
        int sanctioned = groups.stream().mapToInt(WorkforcePlanningResponse.Group::sanctioned).sum();
        long allocated = groups.stream().mapToLong(WorkforcePlanningResponse.Group::allocated).sum();
        long occupied = groups.stream().mapToLong(WorkforcePlanningResponse.Group::occupied).sum();
        long vacant = groups.stream().mapToLong(WorkforcePlanningResponse.Group::vacant).sum();
        long reserved = groups.stream().mapToLong(WorkforcePlanningResponse.Group::reserved).sum();
        long unavailable = groups.stream().mapToLong(WorkforcePlanningResponse.Group::unavailable).sum();
        long unallocated = groups.stream().mapToLong(WorkforcePlanningResponse.Group::unallocated).sum();
        long excessSeats = groups.stream().mapToLong(WorkforcePlanningResponse.Group::excessSeats).sum();
        long excessIncumbents = groups.stream().mapToLong(WorkforcePlanningResponse.Group::excessIncumbents).sum();
        return new StockSummary(sanctioned, allocated, occupied, vacant, reserved, unavailable, unallocated, excessSeats, excessIncumbents);
    }

    // ---- recruitment workflow ----------------------------------------------------

    private RecruitmentSummary recruitmentSummary() {
        long openRequisitions = countRequisitions("SUBMITTED") + countRequisitions("APPROVED");
        long awaitingAppointment = countRequisitions("APPROVED");
        long appointedPendingJoining = countAppointments("APPROVED");
        long joined = countAppointments("JOINED");
        return new RecruitmentSummary(openRequisitions, awaitingAppointment, appointedPendingJoining, joined);
    }

    private long countRequisitions(String status) {
        try {
            Long n = jdbc.queryForObject("select count(*) from recruitment_requisitions where status=?", Long.class, status);
            return n != null ? n : 0L;
        } catch (Exception e) {
            return 0L;
        }
    }

    private long countAppointments(String status) {
        try {
            Long n = jdbc.queryForObject("select count(*) from recruitment_appointments where status=?", Long.class, status);
            return n != null ? n : 0L;
        } catch (Exception e) {
            return 0L;
        }
    }

    // ---- promotion workflow -------------------------------------------------------

    private PromotionSummary promotionSummary() {
        long pendingApproval = promotionOrders.countByOrderStatus(RpPromotionOrderStatus.SUBMITTED);
        long approvedPendingExecution = promotionOrders.countByOrderStatusIn(
                List.of(RpPromotionOrderStatus.APPROVED, RpPromotionOrderStatus.APPROVED_PENDING_MOVEMENT));
        long executed = promotionOrders.countByOrderStatus(RpPromotionOrderStatus.EXECUTED);
        long failed = promotionOrders.countByOrderStatus(RpPromotionOrderStatus.BLOCKED);
        long expired = promotionOrders.countByOrderStatus(RpPromotionOrderStatus.EXPIRED);
        return new PromotionSummary(pendingApproval, approvedPendingExecution, executed, failed, expired);
    }

    // ---- separation workflow -------------------------------------------------------

    private SeparationSummary separationSummary() {
        long pendingApproval = separationRequests.countByStatus(WorkforceSeparationStatus.SUBMITTED);
        long approved = separationRequests.countByStatus(WorkforceSeparationStatus.APPROVED);
        long effective = separationRequests.countByStatusIn(
                List.of(WorkforceSeparationStatus.EFFECTIVE, WorkforceSeparationStatus.COMPLETED));
        return new SeparationSummary(pendingApproval, approved, effective);
    }

    // ---- anomaly detection (read-only) -------------------------------------------

    private List<AnalyticsDiagnostic> detectAnomalies() {
        List<AnalyticsDiagnostic> result = new ArrayList<>();

        // OCCUPIED posts with no active incumbency row
        try {
            jdbc.queryForList(
                    "select id from post_master where vacancy_status='OCCUPIED' and deleted_at is null " +
                    "and not exists (select 1 from post_incumbency pi where pi.post_id=post_master.id and pi.is_active=true and pi.deleted_at is null)",
                    Long.class)
                    .forEach(postId -> result.add(new AnalyticsDiagnostic("OCCUPIED_WITHOUT_INCUMBENCY", postId,
                            "Post " + postId + " is OCCUPIED but has no active incumbency row")));
        } catch (Exception ignored) {}

        // VACANT posts with an active incumbency row
        try {
            jdbc.queryForList(
                    "select id from post_master where vacancy_status='VACANT' and deleted_at is null " +
                    "and exists (select 1 from post_incumbency pi where pi.post_id=post_master.id and pi.is_active=true and pi.deleted_at is null)",
                    Long.class)
                    .forEach(postId -> result.add(new AnalyticsDiagnostic("VACANT_WITH_ACTIVE_INCUMBENCY", postId,
                            "Post " + postId + " is VACANT but has an active incumbency row")));
        } catch (Exception ignored) {}

        // EXECUTED promotion orders missing their movement request
        try {
            jdbc.queryForList(
                    "select id from rp_promotion_orders where order_status='EXECUTED' and movement_request_id is null",
                    java.util.UUID.class)
                    .forEach(id -> result.add(new AnalyticsDiagnostic("PROMOTION_MISSING_MOVEMENT", null,
                            "Executed promotion order " + id + " has no movement_request_id")));
        } catch (Exception ignored) {}

        // EFFECTIVE separations where the post was not released (still OCCUPIED)
        try {
            jdbc.queryForList(
                    "select s.id from workforce_separation_requests s " +
                    "join post_master p on p.id=s.substantive_post_id " +
                    "where s.status in ('EFFECTIVE','COMPLETED') and p.vacancy_status='OCCUPIED' and p.deleted_at is null",
                    Long.class)
                    .forEach(id -> result.add(new AnalyticsDiagnostic("SEPARATION_MISSING_VACANCY_RELEASE", null,
                            "Separation request " + id + " is EFFECTIVE but substantive post is still OCCUPIED")));
        } catch (Exception ignored) {}

        return result;
    }

    // ---- metric definitions -------------------------------------------------------

    private Map<String, String> metaDefinitions() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("sanctioned", "Total sanctioned strength from the effective SanctionedScaleGroup record on the business date");
        m.put("allocated", "Number of active PostMaster seats mapped to a sanctioned group on the business date");
        m.put("occupied", "Seats with VacancyStatus=OCCUPIED; a seat is occupied when a substantive incumbency is active");
        m.put("vacant", "Seats with VacancyStatus=VACANT and no active substantive incumbency");
        m.put("reserved", "Seats with an active RESERVED_FOR_PROMOTION workflow; counted separately from vacant");
        m.put("unavailable", "Seats that are neither occupied nor straightforwardly vacant (FROZEN, ABOLISHED, APPROVED_PENDING, RESERVED) plus reserved seats");
        m.put("unallocated", "max(0, sanctioned - allocated): sanctioned positions not yet mapped to a seat");
        m.put("excessSeats", "max(0, allocated - sanctioned): seats beyond the sanctioned ceiling");
        m.put("excessIncumbents", "max(0, occupied - sanctioned): incumbents beyond the sanctioned ceiling");
        m.put("openRequisitions", "Recruitment requisitions in SUBMITTED or APPROVED status (workflow count, not stock)");
        m.put("appointedPendingJoining", "Appointments in APPROVED status awaiting physical joining through POST-07");
        m.put("joined", "Appointments where joining movement was executed through POST-07");
        m.put("approvedPendingExecution", "Promotion orders in APPROVED or APPROVED_PENDING_MOVEMENT status");
        m.put("forecastProjections", "Projected vacancies from superannuation dates and approved separation records — these are forecasts, not actual vacancies");
        return m;
    }
}
