package in.gov.jci.hrms.service;
import in.gov.jci.hrms.entity.PostMaster;
/** Read-only target outcome; callers must not infer eligibility outside this contract. */
public record RpPromotionTargetResolution(PostMaster target,String reasonCode){ public boolean eligible(){return target!=null&&reasonCode==null;} public static RpPromotionTargetResolution reject(String code){return new RpPromotionTargetResolution(null,code);} }
