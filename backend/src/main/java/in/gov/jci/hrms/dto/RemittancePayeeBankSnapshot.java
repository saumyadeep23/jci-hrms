package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.*;
import java.util.Objects;
import com.fasterxml.jackson.databind.ObjectMapper;

public final class RemittancePayeeBankSnapshot {
    private RemittancePayeeBankSnapshot(){}
    public static String fingerprint(String details){
        try{return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(details.getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}
    }
    public static boolean matches(ClaimSupplementaryBill b,EmployeeBankAccount account){
        if(b.getParentBillId()!=null)return true;
        if(account==null)return false;
        if(b.getPayeeDetails()==null)return true; // Previously verified records retain their existing audit.
        try{var row=new ObjectMapper().readTree(b.getPayeeDetails());
            return row.path("type").asText().equals("EMPLOYEE") && row.path("bankAccountId").asLong(-1)==account.getId()
                && Objects.equals(row.hasNonNull("bankAccountVersion")?row.get("bankAccountVersion").longValue():null,account.getVersion())
                && Objects.equals(row.path("accountNo").asText(),account.getBankAccountNumber()) && Objects.equals(row.path("ifsc").asText(),account.getBankIfsc());
        }catch(Exception ex){return false;}
    }
    public static String capture(Employee employee,EmployeeBankAccount account){
        var row=new java.util.LinkedHashMap<String,Object>();row.put("type","EMPLOYEE");row.put("name",employee.getFullName());row.put("accountHolder",employee.getFullName());
        row.put("bankAccountId",account.getId());row.put("bankAccountVersion",account.getVersion());row.put("accountNo",account.getBankAccountNumber());row.put("ifsc",account.getBankIfsc());
        try{return new ObjectMapper().writeValueAsString(row);}catch(Exception ex){throw new IllegalStateException(ex);}
    }
}
