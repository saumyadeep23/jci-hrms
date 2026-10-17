package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.ArrearBillBatch;
import in.gov.jci.hrms.entity.ArrearBillLine;
import in.gov.jci.hrms.entity.ArrearBillType;
import in.gov.jci.hrms.entity.PaymentChannel;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.ArrearBillService;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static java.util.stream.Collectors.toList;

/**
 * Arrear Bill Ledger (Employee Claims & Bill Workspace) - manual-entry maker-checker ledger for
 * pay-fixation/promotion/increment/pay-revision/attendance-LWP-correction/claim-correction-topup
 * arrears. See {@link ArrearBillService}'s javadoc for scope; routing to Finance happens via
 * claim_supplementary_bills, never here - this controller never exposes a financial-approval or
 * disbursement action.
 */
@RestController
@RequestMapping("/api/v1/claims-bill/arrears")
public class ArrearBillController {

    private static final String PREPARE = "@rbac.hasPermission(authentication, 'ARREAR_BILL_PREPARE')";
    private static final String VERIFY = "@rbac.hasPermission(authentication, 'ARREAR_BILL_VERIFY')";
    private static final String APPROVE = "@rbac.hasPermission(authentication, 'ARREAR_BILL_APPROVE')";
    private static final String VIEW = "@rbac.hasPermission(authentication, 'CLAIMS_BILL_VIEW') or @rbac.hasPermission(authentication, 'ARREAR_BILL_PREPARE')";

    private final ArrearBillService arrearBillService;

    public ArrearBillController(ArrearBillService arrearBillService) {
        this.arrearBillService = arrearBillService;
    }

    public record CreateBatchRequest(@NotNull ArrearBillType arrearType, @NotNull String sourceOrderRef,
                                      @NotNull LocalDate sourceOrderDate, LocalDate retroPeriodFrom, LocalDate retroPeriodTo) {}

    /** paymentChannel may be omitted - resolved in ArrearBillService.addLine() against the employee's active status: defaults to SUPPLEMENTARY_BILL when unspecified (active or inactive); explicitly requesting SALARY_BATCH for an inactive employee is rejected outright. */
    public record AddLineRequest(@NotNull Long employeeId, @NotNull BigDecimal grossArrearAmount,
                                  BigDecimal cpfEmployerContributionArrear, BigDecimal npsEmployerContributionArrear,
                                  BigDecimal deductionsAmount, String paymentMethod, PaymentChannel paymentChannel) {}

    public record BatchResponse(Long id, ArrearBillType arrearType, String sourceOrderRef, LocalDate sourceOrderDate,
                                 LocalDate retroPeriodFrom, LocalDate retroPeriodTo, String status, String remarks,
                                 Long preparedByEmployeeId, Long verifiedByEmployeeId, Long finalizedByEmployeeId) {
        static BatchResponse of(ArrearBillBatch b) {
            return new BatchResponse(b.getId(), b.getArrearType(), b.getSourceOrderRef(), b.getSourceOrderDate(),
                    b.getRetroPeriodFrom(), b.getRetroPeriodTo(), b.getStatus().name(), b.getRemarks(),
                    b.getPreparedBy() != null ? b.getPreparedBy().getId() : null,
                    b.getVerifiedBy() != null ? b.getVerifiedBy().getId() : null,
                    b.getFinalizedBy() != null ? b.getFinalizedBy().getId() : null);
        }
    }

    public record LineResponse(Long id, Long employeeId, String employeeName, String employeeCode, ArrearBillType arrearType,
                                String sourceOrderRef, BigDecimal grossArrearAmount, BigDecimal cpfEmployerContributionArrear,
                                BigDecimal npsEmployerContributionArrear, BigDecimal deductionsAmount, BigDecimal netPayableAmount,
                                String paymentMethod, PaymentChannel paymentChannel, boolean salaryBatchEligible, Long claimSupplementaryBillId) {
        static LineResponse of(ArrearBillLine l) {
            return new LineResponse(l.getId(), l.getEmployee().getId(), l.getEmployee().getFullName(), l.getEmployee().getEmployeeCode(),
                    l.getArrearType(), l.getSourceOrderRef(), l.getGrossArrearAmount(), l.getCpfEmployerContributionArrear(),
                    l.getNpsEmployerContributionArrear(), l.getDeductionsAmount(), l.getNetPayableAmount(), l.getPaymentMethod(),
                    l.getPaymentChannel(), in.gov.jci.hrms.service.ArrearBillService.isSalaryBatchEligible(l.getEmployee()),
                    l.getClaimSupplementaryBillId());
        }
    }

    @PostMapping
    @PreAuthorize(PREPARE)
    public ResponseEntity<BatchResponse> createBatch(@org.springframework.web.bind.annotation.RequestBody CreateBatchRequest request,
                                                      Authentication authentication) {
        Long preparedBy = SecurityUtils.currentEmployeeId(authentication);
        ArrearBillBatch batch = arrearBillService.prepareBatch(request.arrearType(), request.sourceOrderRef(),
                request.sourceOrderDate(), request.retroPeriodFrom(), request.retroPeriodTo(), preparedBy);
        return ResponseEntity.status(HttpStatus.CREATED).body(BatchResponse.of(batch));
    }

    @GetMapping
    @PreAuthorize(VIEW)
    public List<BatchResponse> list() {
        return arrearBillService.list().stream().map(BatchResponse::of).collect(toList());
    }

    @GetMapping("/{batchId}/lines")
    @PreAuthorize(VIEW)
    public List<LineResponse> lines(@PathVariable Long batchId) {
        return arrearBillService.lines(batchId).stream().map(LineResponse::of).collect(toList());
    }

    @PostMapping("/{batchId}/lines")
    @PreAuthorize(PREPARE)
    public LineResponse addLine(@PathVariable Long batchId, @org.springframework.web.bind.annotation.RequestBody AddLineRequest request) {
        return LineResponse.of(arrearBillService.addLine(batchId, request.employeeId(), request.grossArrearAmount(),
                request.cpfEmployerContributionArrear(), request.npsEmployerContributionArrear(),
                request.deductionsAmount(), request.paymentMethod(), request.paymentChannel()));
    }

    @PostMapping("/{batchId}/verify")
    @PreAuthorize(VERIFY)
    public BatchResponse verify(@PathVariable Long batchId, Authentication authentication) {
        return BatchResponse.of(arrearBillService.verify(batchId, SecurityUtils.currentEmployeeId(authentication)));
    }

    @PostMapping("/{batchId}/finalize")
    @PreAuthorize(APPROVE)
    public BatchResponse finalizeBatch(@PathVariable Long batchId, Authentication authentication) {
        return BatchResponse.of(arrearBillService.finalizeBatch(batchId, SecurityUtils.currentEmployeeId(authentication)));
    }

    @PostMapping("/{batchId}/route")
    @PreAuthorize(APPROVE)
    public BatchResponse route(@PathVariable Long batchId, Authentication authentication) {
        return BatchResponse.of(arrearBillService.route(batchId, SecurityUtils.currentEmployeeId(authentication)));
    }

    @PostMapping("/{batchId}/reject")
    @PreAuthorize(APPROVE)
    public BatchResponse reject(@PathVariable Long batchId) {
        return BatchResponse.of(arrearBillService.reject(batchId));
    }
}
