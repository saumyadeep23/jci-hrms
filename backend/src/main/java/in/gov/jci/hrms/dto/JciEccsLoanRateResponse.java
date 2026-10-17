package in.gov.jci.hrms.dto;
import in.gov.jci.hrms.entity.JciEccsLoanInterestRate;
import java.math.BigDecimal; import java.time.LocalDate;
public record JciEccsLoanRateResponse(Long id,String productCode,BigDecimal annualInterestRate,LocalDate effectiveFrom,LocalDate effectiveTo,String approvedReference){public static JciEccsLoanRateResponse from(JciEccsLoanInterestRate r){return new JciEccsLoanRateResponse(r.getId(),r.getLoanProduct().getProductCode().name(),r.getAnnualInterestRate(),r.getEffectiveFrom(),r.getEffectiveTo(),r.getApprovedReference());}}
