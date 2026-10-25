package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PayrollSalarySlipDispatchJob;

import java.time.Instant;

public record PayrollSalarySlipDispatchJobResponse(
        Long id,
        Long batchId,
        String status,
        int totalRecipients,
        int sentCount,
        int failedCount,
        Instant createdAt,
        Instant completedAt) {

    public static PayrollSalarySlipDispatchJobResponse from(PayrollSalarySlipDispatchJob job) {
        return new PayrollSalarySlipDispatchJobResponse(job.getId(), job.getBatch().getId(), job.getStatus().name(),
                job.getTotalRecipients(), job.getSentCount(), job.getFailedCount(), job.getCreatedAt(), job.getCompletedAt());
    }
}
