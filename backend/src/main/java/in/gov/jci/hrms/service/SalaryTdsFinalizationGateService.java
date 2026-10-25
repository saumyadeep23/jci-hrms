package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.PayrollMonthlyRecord;
import in.gov.jci.hrms.entity.SalaryTdsEntry;
import in.gov.jci.hrms.entity.SalaryTdsEntryStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyRecordRepository;
import in.gov.jci.hrms.repository.SalaryTdsEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Fail-closed gate called from PayrollBatchComputationService.finalizeBatch(): every employee THIS
 * RUN actually produced a PayrollMonthlyRecord for must have an APPROVED SalaryTdsEntry at the
 * batch's current run_version. Deliberately checks the run's own record set, not a fresh
 * employeeRepository.findByStatus(ACTIVE) query - an employee's status can change between
 * calculation and finalisation, and that must not change who gets checked here.
 */
@Service
@Transactional(readOnly = true)
public class SalaryTdsFinalizationGateService {

    private final PayrollBatchRepository payrollBatchRepository;
    private final PayrollMonthlyRecordRepository payrollMonthlyRecordRepository;
    private final SalaryTdsEntryRepository salaryTdsEntryRepository;

    public SalaryTdsFinalizationGateService(PayrollBatchRepository payrollBatchRepository,
                                             PayrollMonthlyRecordRepository payrollMonthlyRecordRepository,
                                             SalaryTdsEntryRepository salaryTdsEntryRepository) {
        this.payrollBatchRepository = payrollBatchRepository;
        this.payrollMonthlyRecordRepository = payrollMonthlyRecordRepository;
        this.salaryTdsEntryRepository = salaryTdsEntryRepository;
    }

    public void assertAllApproved(Long batchId) {
        var batch = payrollBatchRepository.findById(batchId)
                .orElseThrow(() -> new MasterDataNotFoundException("Payroll Batch", batchId));
        int runVersion = batch.getRunVersion();
        List<PayrollMonthlyRecord> records = payrollMonthlyRecordRepository.findByBatch_Id(batchId);

        List<String> missing = new ArrayList<>();
        for (PayrollMonthlyRecord record : records) {
            Long employeeId = record.getEmployee().getId();
            SalaryTdsEntry entry = salaryTdsEntryRepository
                    .findByPayrollBatch_IdAndEmployee_IdAndBatchRunVersion(batchId, employeeId, runVersion)
                    .orElse(null);
            if (entry == null || entry.getStatus() != SalaryTdsEntryStatus.APPROVED) {
                missing.add(record.getEmpCode());
            }
        }

        if (!missing.isEmpty()) {
            throw new BusinessRuleViolationException(
                    "Payroll batch " + batchId + " cannot be finalised - Salary TDS not approved for "
                            + missing.size() + " employee(s): " + String.join(", ", missing.subList(0, Math.min(10, missing.size())))
                            + (missing.size() > 10 ? ", ..." : ""));
        }
    }
}
