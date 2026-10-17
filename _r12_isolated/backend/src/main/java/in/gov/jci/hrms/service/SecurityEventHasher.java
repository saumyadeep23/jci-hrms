package in.gov.jci.hrms.service;
import java.nio.charset.StandardCharsets;import java.security.MessageDigest;import java.util.Map;import java.util.TreeMap;
public final class SecurityEventHasher {
 private SecurityEventHasher(){}
 public static String hash(String previousHash,long sequence,String category,String severity,String reason,Map<String,Object> safeContext){
  String canonical=String.valueOf(previousHash)+"|"+sequence+"|"+category+"|"+severity+"|"+String.valueOf(reason)+"|"+new TreeMap<>(safeContext);
  try{return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException("Security event integrity hashing failed",e);}
 }
}
