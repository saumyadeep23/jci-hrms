package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.DeviceType;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.RegisteredDevice;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DeviceCredentialServiceTest {

    private final DeviceCredentialService service = new DeviceCredentialService();
    private Employee employee;
    private KeyPair keyPair;

    @BeforeEach
    void setUp() throws Exception {
        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Field Officer");
        employee = new Employee("EMP-001", "Asha", "Rao", "asha.rao@example.com", LocalDate.of(2024, 1, 15), department, designation);
        ReflectionTestUtils.setField(employee, "id", 1L);

        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        keyPair = generator.generateKeyPair();
    }

    private RegisteredDevice approvedDeviceWithKey() {
        RegisteredDevice device = new RegisteredDevice(employee, "Phone", DeviceType.ANDROID_MOBILE, "device-1", "Android");
        ReflectionTestUtils.setField(device, "id", 10L);
        device.attachPublicKey(Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded()), "EC_P256");
        device.approve(employee, Instant.now());
        device.issueCredential(UUID.randomUUID(), Instant.now());
        return device;
    }

    private byte[] sign(byte[] data) throws Exception {
        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(keyPair.getPrivate());
        signer.update(data);
        return signer.sign();
    }

    @Test
    void verifiesAGenuineSignatureFromTheDevicesOwnKey() throws Exception {
        RegisteredDevice device = approvedDeviceWithKey();
        byte[] data = "challenge-nonce-bytes".getBytes();

        assertThat(service.verifySignature(device, data, sign(data))).isTrue();
    }

    @Test
    void rejectsASignatureFromADifferentKeypair() throws Exception {
        RegisteredDevice device = approvedDeviceWithKey();
        byte[] data = "challenge-nonce-bytes".getBytes();

        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair otherKeyPair = generator.generateKeyPair();
        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(otherKeyPair.getPrivate());
        signer.update(data);

        assertThat(service.verifySignature(device, data, signer.sign())).isFalse();
    }

    @Test
    void rejectsWhenTheSignedDataWasTampered() throws Exception {
        RegisteredDevice device = approvedDeviceWithKey();
        byte[] signature = sign("original-data".getBytes());

        assertThat(service.verifySignature(device, "tampered-data".getBytes(), signature)).isFalse();
    }

    @Test
    void rejectsWhenTheDeviceIsNotApproved() throws Exception {
        RegisteredDevice device = new RegisteredDevice(employee, "Phone", DeviceType.ANDROID_MOBILE, "device-2", "Android");
        device.attachPublicKey(Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded()), "EC_P256");
        byte[] data = "challenge-nonce-bytes".getBytes();

        assertThat(service.verifySignature(device, data, sign(data))).isFalse();
    }

    @Test
    void rejectsWhenTheDevicesCredentialWasRevoked() throws Exception {
        RegisteredDevice device = approvedDeviceWithKey();
        device.revoke(employee, Instant.now());
        byte[] data = "challenge-nonce-bytes".getBytes();

        assertThat(service.verifySignature(device, data, sign(data))).isFalse();
    }

    @Test
    void rejectsWhenNoPublicKeyIsAttached() throws Exception {
        RegisteredDevice device = new RegisteredDevice(employee, "Phone", DeviceType.ANDROID_MOBILE, "device-3", "Android");
        device.approve(employee, Instant.now());
        byte[] data = "challenge-nonce-bytes".getBytes();

        assertThat(service.verifySignature(device, data, sign(data))).isFalse();
    }

    @Test
    void rejectsAnUnsupportedKeyAlgorithm() throws Exception {
        RegisteredDevice device = new RegisteredDevice(employee, "Phone", DeviceType.ANDROID_MOBILE, "device-4", "Android");
        device.attachPublicKey(Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded()), "RSA_4096_QUANTUM");
        device.approve(employee, Instant.now());
        device.issueCredential(UUID.randomUUID(), Instant.now());
        byte[] data = "challenge-nonce-bytes".getBytes();

        assertThat(service.verifySignature(device, data, sign(data))).isFalse();
    }

    @Test
    void rejectsGarbageSignatureBytesWithoutThrowing() {
        RegisteredDevice device = approvedDeviceWithKey();

        assertThat(service.verifySignature(device, "data".getBytes(), new byte[]{1, 2, 3})).isFalse();
    }
}
