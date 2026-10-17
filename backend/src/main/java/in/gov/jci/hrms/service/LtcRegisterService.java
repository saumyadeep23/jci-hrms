package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LtcRegisterEntry;
import in.gov.jci.hrms.entity.LtcApplication;
import in.gov.jci.hrms.entity.LtcApplicationStatus;
import in.gov.jci.hrms.entity.LtcEntitlementLedger;
import in.gov.jci.hrms.entity.LtcSanctionLedger;
import in.gov.jci.hrms.entity.LtcServiceBookHandoff;
import in.gov.jci.hrms.entity.LtcTadaHandoff;
import in.gov.jci.hrms.entity.LtcWithdrawal;
import in.gov.jci.hrms.repository.LtcApplicationRepository;
import in.gov.jci.hrms.repository.LtcSanctionLedgerRepository;
import in.gov.jci.hrms.repository.LtcServiceBookHandoffRepository;
import in.gov.jci.hrms.repository.LtcTadaHandoffRepository;
import in.gov.jci.hrms.repository.LtcWithdrawalRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * LTC-9 Register Service.
 *
 * <p>Searchable/filterable register over existing LTC application, entitlement,
 * sanction, withdrawal, and handoff data. Read-only — creates no new records.
 */
@Service
@Transactional(readOnly = true)
public class LtcRegisterService {

    private final LtcApplicationRepository applicationRepository;
    private final LtcSanctionLedgerRepository sanctionLedgerRepository;
    private final LtcWithdrawalRepository withdrawalRepository;
    private final LtcServiceBookHandoffRepository serviceBookHandoffRepository;
    private final LtcTadaHandoffRepository tadaHandoffRepository;
    private final EntityManager em;

    public LtcRegisterService(
            LtcApplicationRepository applicationRepository,
            LtcSanctionLedgerRepository sanctionLedgerRepository,
            LtcWithdrawalRepository withdrawalRepository,
            LtcServiceBookHandoffRepository serviceBookHandoffRepository,
            LtcTadaHandoffRepository tadaHandoffRepository,
            EntityManager em) {
        this.applicationRepository = applicationRepository;
        this.sanctionLedgerRepository = sanctionLedgerRepository;
        this.withdrawalRepository = withdrawalRepository;
        this.serviceBookHandoffRepository = serviceBookHandoffRepository;
        this.tadaHandoffRepository = tadaHandoffRepository;
        this.em = em;
    }

    /**
     * Paginated register with optional filters.
     *
     * @param employeeCode  partial match on employee_code (null = no filter)
     * @param ltcType       exact match on ltc_type (null = no filter)
     * @param status        exact match on application status (null = no filter)
     * @param blockStartYear filter on entitlement block_start_year (null = no filter)
     * @param journeyFrom   journey_start_date >= this (null = no filter)
     * @param journeyTo     journey_end_date <= this (null = no filter)
     */
    public Page<LtcRegisterEntry> findRegister(
            String employeeCode,
            String ltcType,
            LtcApplicationStatus status,
            Integer blockStartYear,
            LocalDate journeyFrom,
            LocalDate journeyTo,
            Pageable pageable) {

        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<LtcApplication> query = cb.createQuery(LtcApplication.class);
        Root<LtcApplication> app = query.from(LtcApplication.class);
        Join<LtcApplication, LtcEntitlementLedger> ent = app.join("entitlement", JoinType.LEFT);

        List<Predicate> predicates = buildPredicates(cb, app, ent, employeeCode, ltcType, status, blockStartYear, journeyFrom, journeyTo);
        query.where(predicates.toArray(new Predicate[0]));
        query.orderBy(cb.desc(app.get("createdAt")));

        TypedQuery<LtcApplication> tq = em.createQuery(query);
        if (!pageable.isUnpaged()) {
            tq.setFirstResult((int) pageable.getOffset());
            tq.setMaxResults(pageable.getPageSize());
        }
        List<LtcApplication> apps = tq.getResultList();

        // Count query
        CriteriaQuery<Long> countQuery = cb.createQuery(Long.class);
        Root<LtcApplication> countApp = countQuery.from(LtcApplication.class);
        Join<LtcApplication, LtcEntitlementLedger> countEnt = countApp.join("entitlement", JoinType.LEFT);
        List<Predicate> countPreds = buildPredicates(cb, countApp, countEnt, employeeCode, ltcType, status, blockStartYear, journeyFrom, journeyTo);
        countQuery.select(cb.count(countApp)).where(countPreds.toArray(new Predicate[0]));
        long total = em.createQuery(countQuery).getSingleResult();

        List<LtcRegisterEntry> entries = enrichApplications(apps);
        return new PageImpl<>(entries, pageable, total);
    }

    private List<Predicate> buildPredicates(
            CriteriaBuilder cb,
            Root<LtcApplication> app,
            Join<LtcApplication, LtcEntitlementLedger> ent,
            String employeeCode, String ltcType, LtcApplicationStatus status,
            Integer blockStartYear, LocalDate journeyFrom, LocalDate journeyTo) {

        List<Predicate> preds = new ArrayList<>();
        if (employeeCode != null && !employeeCode.isBlank()) {
            preds.add(cb.like(cb.lower(app.get("employeeCode")), "%" + employeeCode.trim().toLowerCase() + "%"));
        }
        if (ltcType != null && !ltcType.isBlank()) {
            preds.add(cb.equal(app.get("ltcType"), ltcType));
        }
        if (status != null) {
            preds.add(cb.equal(app.get("status"), status));
        }
        if (blockStartYear != null) {
            preds.add(cb.equal(ent.get("blockStartYear"), blockStartYear));
        }
        if (journeyFrom != null) {
            preds.add(cb.greaterThanOrEqualTo(app.get("journeyStartDate"), journeyFrom));
        }
        if (journeyTo != null) {
            preds.add(cb.lessThanOrEqualTo(app.get("journeyEndDate"), journeyTo));
        }
        return preds;
    }

    private List<LtcRegisterEntry> enrichApplications(List<LtcApplication> apps) {
        if (apps.isEmpty()) return List.of();

        // Bulk-fetch related data to avoid N+1
        List<Long> appIds = apps.stream().map(LtcApplication::getId).collect(Collectors.toList());
        List<Long> sanctionIds = apps.stream()
                .filter(a -> a.getSanctionId() != null)
                .map(LtcApplication::getSanctionId)
                .collect(Collectors.toList());

        Map<Long, LtcSanctionLedger> sanctions = sanctionIds.isEmpty()
                ? Map.of()
                : sanctionLedgerRepository.findAllById(sanctionIds).stream()
                        .collect(Collectors.toMap(LtcSanctionLedger::getId, s -> s));

        Map<Long, LtcWithdrawal> withdrawals = withdrawalRepository
                .findLatestByApplicationIds(appIds).stream()
                .collect(Collectors.toMap(w -> w.getApplication().getId(), w -> w, (a, b) -> a));

        Map<Long, LtcServiceBookHandoff> sbHandoffs = sanctionIds.isEmpty()
                ? Map.of()
                : serviceBookHandoffRepository.findBySanction_IdIn(sanctionIds).stream()
                        .collect(Collectors.toMap(h -> h.getSanction().getId(), h -> h, (a, b) -> a));

        Map<Long, LtcTadaHandoff> tadaHandoffs = sanctionIds.isEmpty()
                ? Map.of()
                : tadaHandoffRepository.findBySanction_IdIn(sanctionIds).stream()
                        .collect(Collectors.toMap(h -> h.getSanction().getId(), h -> h, (a, b) -> a));

        return apps.stream().map(a -> toEntry(a, sanctions, withdrawals, sbHandoffs, tadaHandoffs))
                .collect(Collectors.toList());
    }

    private LtcRegisterEntry toEntry(
            LtcApplication a,
            Map<Long, LtcSanctionLedger> sanctions,
            Map<Long, LtcWithdrawal> withdrawals,
            Map<Long, LtcServiceBookHandoff> sbHandoffs,
            Map<Long, LtcTadaHandoff> tadaHandoffs) {

        LtcRegisterEntry e = new LtcRegisterEntry();
        e.setApplicationId(a.getId());
        e.setApplicationRef(a.getApplicationRef());
        e.setEmployeeCode(a.getEmployeeCode());
        e.setEmployeeName(a.getEmployee() != null ? employeeName(a.getEmployee()) : null);
        e.setLtcType(a.getLtcType());
        e.setApplicationStatus(a.getStatus().name());
        e.setScrutinyRoute(a.getScrutinyRoute());
        e.setJourneyStartDate(a.getJourneyStartDate());
        e.setJourneyEndDate(a.getJourneyEndDate());
        e.setJourneyFrom(a.getJourneyFrom());
        e.setJourneyTo(a.getJourneyTo());
        e.setSubmittedAt(a.getSubmittedAt());
        e.setCreatedAt(a.getCreatedAt());

        LtcEntitlementLedger ent = a.getEntitlement();
        if (ent != null) {
            e.setRegime(ent.getRegime());
            e.setEntitlementType(ent.getEntitlementType());
            e.setBlockStartYear(ent.getBlockStartYear());
            e.setBlockEndYear(ent.getBlockEndYear());
            e.setSubBlockStartYear(ent.getSubBlockStartYear());
            e.setSubBlockEndYear(ent.getSubBlockEndYear());
            e.setFreshRecruitServiceYear(ent.getFreshRecruitServiceYear());
            e.setCarryForward(ent.isCarryForward());
        }

        if (a.getSanctionId() != null) {
            LtcSanctionLedger s = sanctions.get(a.getSanctionId());
            if (s != null) {
                e.setSanctionRef(s.getSanctionReference());
                e.setSanctionedAt(s.getSanctionedAt());

                LtcServiceBookHandoff sbh = sbHandoffs.get(s.getId());
                if (sbh != null) e.setServiceBookHandoffStatus(sbh.getHandoffStatus().name());

                LtcTadaHandoff tada = tadaHandoffs.get(s.getId());
                if (tada != null) e.setTadaHandoffStatus(tada.getHandoffStatus().name());
            }
        }

        LtcWithdrawal wd = withdrawals.get(a.getId());
        if (wd != null) {
            e.setWithdrawalRef(wd.getWithdrawalRef());
            e.setWithdrawalStatus(wd.getStatus().name());
        }

        return e;
    }

    private String employeeName(in.gov.jci.hrms.entity.Employee emp) {
        if (emp == null) return null;
        String first = emp.getFirstName() != null ? emp.getFirstName() : "";
        String last = emp.getLastName() != null ? emp.getLastName() : "";
        return (first + " " + last).trim();
    }

    /** Export register as CSV bytes. Applies the same filters as findRegister but no pagination. */
    public byte[] exportCsv(
            String employeeCode, String ltcType, LtcApplicationStatus status,
            Integer blockStartYear, LocalDate journeyFrom, LocalDate journeyTo) {

        Page<LtcRegisterEntry> all = findRegister(employeeCode, ltcType, status, blockStartYear,
                journeyFrom, journeyTo, Pageable.unpaged());

        StringBuilder sb = new StringBuilder();
        sb.append("ApplicationRef,EmployeeCode,EmployeeName,LtcType,Regime,EntitlementType,")
          .append("BlockStartYear,BlockEndYear,SubBlockStartYear,SubBlockEndYear,FreshRecruitServiceYear,")
          .append("CarryForward,ApplicationStatus,ScrutinyRoute,JourneyFrom,JourneyTo,")
          .append("JourneyStartDate,JourneyEndDate,SubmittedAt,SanctionRef,SanctionedAt,")
          .append("WithdrawalRef,WithdrawalStatus,ServiceBookHandoffStatus,TadaHandoffStatus\n");

        for (LtcRegisterEntry r : all.getContent()) {
            sb.append(csv(r.getApplicationRef())).append(',')
              .append(csv(r.getEmployeeCode())).append(',')
              .append(csv(r.getEmployeeName())).append(',')
              .append(csv(r.getLtcType())).append(',')
              .append(csv(r.getRegime())).append(',')
              .append(csv(r.getEntitlementType())).append(',')
              .append(r.getBlockStartYear() != null ? r.getBlockStartYear() : "").append(',')
              .append(r.getBlockEndYear() != null ? r.getBlockEndYear() : "").append(',')
              .append(r.getSubBlockStartYear() != null ? r.getSubBlockStartYear() : "").append(',')
              .append(r.getSubBlockEndYear() != null ? r.getSubBlockEndYear() : "").append(',')
              .append(r.getFreshRecruitServiceYear() != null ? r.getFreshRecruitServiceYear() : "").append(',')
              .append(r.isCarryForward()).append(',')
              .append(csv(r.getApplicationStatus())).append(',')
              .append(csv(r.getScrutinyRoute())).append(',')
              .append(csv(r.getJourneyFrom())).append(',')
              .append(csv(r.getJourneyTo())).append(',')
              .append(r.getJourneyStartDate() != null ? r.getJourneyStartDate() : "").append(',')
              .append(r.getJourneyEndDate() != null ? r.getJourneyEndDate() : "").append(',')
              .append(r.getSubmittedAt() != null ? r.getSubmittedAt() : "").append(',')
              .append(csv(r.getSanctionRef())).append(',')
              .append(r.getSanctionedAt() != null ? r.getSanctionedAt() : "").append(',')
              .append(csv(r.getWithdrawalRef())).append(',')
              .append(csv(r.getWithdrawalStatus())).append(',')
              .append(csv(r.getServiceBookHandoffStatus())).append(',')
              .append(csv(r.getTadaHandoffStatus())).append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private String csv(Object val) {
        if (val == null) return "";
        String s = val.toString().replace("\"", "\"\"");
        return s.contains(",") || s.contains("\"") || s.contains("\n") ? "\"" + s + "\"" : s;
    }
}
