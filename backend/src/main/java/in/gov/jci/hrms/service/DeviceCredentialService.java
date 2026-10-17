package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.DeviceApprovalStatus;
import in.gov.jci.hrms.entity.RegisteredDevice;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Map;

/**
 * Verifies the server-issued device credential: an asymmetric keypair the device itself generates
 * (ideally hardware-backed - Android Keystore / iOS Secure Enclave), submitting only the public key
 * at registration (RegisteredDevice.publicKey/keyAlgorithm, V237). The server never sees, stores,
 * or needs a private key - it only verifies signatures the device produces over a server-issued
 * challenge nonce (see BiometricChallengeService). Any failure - missing key, unsupported
 * algorithm, revoked/unapproved device, malformed signature - fails closed (returns false), never
 * throws past this boundary, so a crypto surprise can never be mistaken for a pass upstream.
 */
@Service
public class DeviceCredentialService {

    private static final Logger log = LoggerFactory.getLogger(DeviceCredentialService.class);

    private static final Map<String, String> JAVA_SIGNATURE_ALGORITHM = Map.of(
            "EC_P256", "SHA256withECDSA"
    );
    private static final Map<String, String> JAVA_KEY_FACTORY_ALGORITHM = Map.of(
            "EC_P256", "EC"
    );

    public boolean verifySignature(RegisteredDevice device, byte[] data, byte[] signature) {
        try {
            if (device.getStatus() != DeviceApprovalStatus.APPROVED || device.getCredentialId() == null || device.getCredentialRevokedAt() != null) {
                return false;
            }
            String keyAlgorithm = device.getKeyAlgorithm();
            String publicKeyBase64 = device.getPublicKey();
            if (keyAlgorithm == null || publicKeyBase64 == null) {
                return false;
            }
            String keyFactoryAlgorithm = JAVA_KEY_FACTORY_ALGORITHM.get(keyAlgorithm);
            String signatureAlgorithm = JAVA_SIGNATURE_ALGORITHM.get(keyAlgorithm);
            if (keyFactoryAlgorithm == null || signatureAlgorithm == null) {
                log.warn("Unsupported device key algorithm '{}' for device {}", keyAlgorithm, device.getId());
                return false;
            }
            PublicKey publicKey = decodePublicKey(publicKeyBase64, keyFactoryAlgorithm);
            Signature verifier = Signature.getInstance(signatureAlgorithm);
            verifier.initVerify(publicKey);
            verifier.update(data);
            return verifier.verify(signature);
        } catch (Exception e) {
            log.warn("Device credential signature verification failed for device {}: {}", device.getId(), e.getMessage());
            return false;
        }
    }

    private PublicKey decodePublicKey(String base64, String keyFactoryAlgorithm) throws NoSuchAlgorithmException, InvalidKeySpecException {
        byte[] encoded = Base64.getDecoder().decode(base64);
        KeyFactory keyFactory = KeyFactory.getInstance(keyFactoryAlgorithm);
        return keyFactory.generatePublic(new X509EncodedKeySpec(encoded));
    }
}
