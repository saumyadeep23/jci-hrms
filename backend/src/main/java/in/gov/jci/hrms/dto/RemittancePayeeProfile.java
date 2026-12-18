package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;

/** Bank instructions belong to this recipient payment, never the deceased employee's bank master. */
@com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown=true)
public record RemittancePayeeProfile(String type,Long nomineeId,String name,String relationship,BigDecimal share,
        String accountHolder,String accountNo,String ifsc,String bankName,String branch,
        Long bankProofId,Long entitlementProofId,Long hrVerifiedBy,String hrVerifiedAt) {
    public static RemittancePayeeProfile read(String json) {
        if(json==null)return null;
        try{return new ObjectMapper().readValue(json,RemittancePayeeProfile.class);}
        catch(Exception ex){throw new BusinessRuleViolationException("Recipient payment details could not be read");}
    }
    public String json(){try{return new ObjectMapper().writeValueAsString(this);}catch(Exception ex){throw new IllegalStateException(ex);}}
    public boolean complete(){return name!=null && !name.isBlank() && accountHolder!=null && !accountHolder.isBlank()
        && accountNo!=null && accountNo.matches("[0-9]{6,35}") && ifsc!=null && ifsc.matches("[A-Z]{4}0[A-Z0-9]{6}")
        && bankName!=null && !bankName.isBlank() && branch!=null && !branch.isBlank();}
    public RemittancePayeeProfile withDocuments(Long bank,Long entitlement){return new RemittancePayeeProfile(type,nomineeId,name,relationship,share,accountHolder,accountNo,ifsc,bankName,branch,bank,entitlement,null,null);}
    public RemittancePayeeProfile verified(Long actor,String when){return new RemittancePayeeProfile(type,nomineeId,name,relationship,share,accountHolder,accountNo,ifsc,bankName,branch,bankProofId,entitlementProofId,actor,when);}
}
