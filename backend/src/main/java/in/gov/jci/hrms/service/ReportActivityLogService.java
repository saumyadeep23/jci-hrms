package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.ReportActivityLogResponse;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.ReportActivityLog;
import in.gov.jci.hrms.entity.ReportActivityOutcome;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import in.gov.jci.hrms.repository.ReportActivityLogRepository;
import in.gov.jci.hrms.repository.ReportActivityLogSpecifications;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * The only writer of report_activity_log (V244) - every salary-slip download (single or bulk
 * dispatch), salary-register export, and statutory schedule report calls {@link #record} right after
 * generating its output. Logs metadata only; the caller's own PDF/CSV/XLSX bytes never reach this
 * class. Each call runs in its OWN new transaction (REQUIRES_NEW) so a logging failure, or the
 * caller's surrounding transaction later rolling back for an unrelated reason, never erases the
 * activity record of something that genuinely happened - and, symmetrically, this class never fails
 * the caller's real work if the log write itself has a problem (caught and swallowed with a log line,
 * not rethrown - an activity log is a record of best effort, not a system of record the user's actual
 * report generation should ever be blocked by).
 */
@Service
public class ReportActivityLogService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ReportActivityLogService.class);

    private final ReportActivityLogRepository repository;
    private final PayrollBatchRepository payrollBatchRepository;
    private final RegionalOfficeRepository regionalOfficeRepository;
    private final EmployeeRepository employeeRepository;

    public ReportActivityLogService(ReportActivityLogRepository repository, PayrollBatchRepository payrollBatchRepository,
                                     RegionalOfficeRepository regionalOfficeRepository, EmployeeRepository employeeRepository) {
        this.repository = repository;
        this.payrollBatchRepository = payrollBatchRepository;
        this.regionalOfficeRepository = regionalOfficeRepository;
        this.employeeRepository = employeeRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordSuccess(String reportType, String financialYear, Integer payrollMonth, Integer payrollYear,
                               Long batchId, Long regionalOfficeId, Long actorEmployeeId, String outputReference) {
        record(reportType, financialYear, payrollMonth, payrollYear, batchId, regionalOfficeId, actorEmployeeId,
                ReportActivityOutcome.SUCCESS, outputReference, null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(String reportType, String financialYear, Integer payrollMonth, Integer payrollYear,
                               Long batchId, Long regionalOfficeId, Long actorEmployeeId, String failureDetail) {
        record(reportType, financialYear, payrollMonth, payrollYear, batchId, regionalOfficeId, actorEmployeeId,
                ReportActivityOutcome.FAILURE, null, failureDetail);
    }

    private void record(String reportType, String financialYear, Integer payrollMonth, Integer payrollYear,
                         Long batchId, Long regionalOfficeId, Long actorEmployeeId, ReportActivityOutcome outcome,
                         String outputReference, String failureDetail) {
        try {
            PayrollBatch batch = batchId != null ? payrollBatchRepository.findById(batchId).orElse(null) : null;
            RegionalOffice office = regionalOfficeId != null ? regionalOfficeRepository.findById(regionalOfficeId).orElse(null) : null;
            Employee actor = actorEmployeeId != null ? employeeRepository.findById(actorEmployeeId).orElse(null) : null;
            repository.save(new ReportActivityLog(reportType, financialYear, payrollMonth, payrollYear, batch, office, actor,
                    outcome, outputReference, failureDetail));
        } catch (Exception e) {
            log.warn("Failed to record report activity log entry (reportType={}, batchId={}) - the underlying report action itself was not affected",
                    reportType, batchId, e);
        }
    }

    @Transactional(readOnly = true)
    public Page<ReportActivityLogResponse> search(String reportType, Long batchId, Long actorEmployeeId,
                                                    Instant fromDate, Instant toDate, Pageable pageable) {
        Pageable ordered = pageable.getSort().isSorted() ? pageable
                : org.springframework.data.domain.PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(Sort.Direction.DESC, "generatedAt"));
        return repository.findAll(ReportActivityLogSpecifications.matching(reportType, batchId, actorEmployeeId, fromDate, toDate), ordered)
                .map(ReportActivityLogResponse::from);
    }
}
