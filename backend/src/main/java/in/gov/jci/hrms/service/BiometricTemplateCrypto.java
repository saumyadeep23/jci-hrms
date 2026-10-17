package in.gov.jci.hrms.service;

import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * AES-256-GCM envelope for biometric material (enrolled face templates, and any remote-enrolment
 * review media). Deliberately a separate key from {@link DocumentVaultCrypto}'s document vault -
 * biometric data is more sensitive than an ordinary uploaded document, and a compromise of one key
 * must not also expose the other. The key is supplied only at runtime.
 */
@Component
public class BiometricTemplateCrypto {
    private static final byte[] MAGIC = "JBTC1".getBytes(StandardCharsets.US_ASCII);
    private final String keyId; private final String encodedKey; private final Environment environment;
    private SecretKeySpec key;
    public BiometricTemplateCrypto(@Value("${hrms.biometric-vault.kek-id:}") String keyId,
            @Value("${HRMS_BIOMETRIC_VAULT_KEK_BASE64:}") String encodedKey, Environment environment) {
        this.keyId=keyId; this.encodedKey=encodedKey; this.environment=environment;
    }
    @PostConstruct void validate() {
        boolean production=Arrays.stream(environment.getActiveProfiles()).anyMatch(p->p.equalsIgnoreCase("prod")||p.equalsIgnoreCase("staging"));
        if(encodedKey==null||encodedKey.isBlank()) { if(production) throw new IllegalStateException("Biometric vault KEK is required in staging/prod"); return; }
        byte[] raw; try { raw=Base64.getDecoder().decode(encodedKey); } catch(IllegalArgumentException e) { throw new IllegalStateException("Biometric vault KEK must be base64",e); }
        if(keyId==null||keyId.isBlank()||raw.length!=32) throw new IllegalStateException("Biometric vault KEK id and a 32-byte key are required");
        key=new SecretKeySpec(raw,"AES");
    }
    public byte[] encrypt(byte[] plain) {
        if(key==null) return plain;
        try { byte[] nonce=new byte[12];new SecureRandom().nextBytes(nonce); Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key,new GCMParameterSpec(128,nonce));byte[] encrypted=c.doFinal(plain);byte[] out=new byte[MAGIC.length+nonce.length+encrypted.length];System.arraycopy(MAGIC,0,out,0,MAGIC.length);System.arraycopy(nonce,0,out,MAGIC.length,nonce.length);System.arraycopy(encrypted,0,out,MAGIC.length+nonce.length,encrypted.length);return out; } catch(Exception e){throw new IllegalStateException("Biometric vault encryption failed",e);}
    }
    public byte[] decrypt(byte[] stored) {
        if(!isEncrypted(stored)) return stored; // backwards-compatible legacy object (pre-V238 plaintext template)
        if(key==null) throw new IllegalStateException("Biometric vault KEK is required to read encrypted biometric material");
        try { byte[] nonce=Arrays.copyOfRange(stored,MAGIC.length,MAGIC.length+12);byte[] payload=Arrays.copyOfRange(stored,MAGIC.length+12,stored.length);Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,nonce));return c.doFinal(payload); } catch(Exception e){throw new IllegalStateException("Biometric vault decryption failed",e);}
    }
    private boolean isEncrypted(byte[] value){return value.length>MAGIC.length+12+16&&Arrays.equals(MAGIC,Arrays.copyOf(value,MAGIC.length));}
}
