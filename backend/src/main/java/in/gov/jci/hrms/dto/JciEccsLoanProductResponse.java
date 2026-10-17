package in.gov.jci.hrms.dto;
import in.gov.jci.hrms.entity.JciEccsLoanProduct;
import java.math.BigDecimal;
public record JciEccsLoanProductResponse(Long id,String productCode,String productName,BigDecimal maxAmount,int maxTenureMonths,boolean topupAllowed,BigDecimal topupMinRepaidPct,boolean active){ public static JciEccsLoanProductResponse from(JciEccsLoanProduct p){return new JciEccsLoanProductResponse(p.getId(),p.getProductCode().name(),p.getProductName(),p.getMaxAmount(),p.getMaxTenureMonths(),p.isTopupAllowed(),p.getTopupMinRepaidPct(),p.isActive());}}
