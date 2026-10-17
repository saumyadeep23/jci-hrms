package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.PasswordCredential;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.PasswordCredentialRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns the one {@link PasswordCredential} row per user - creation (initial setup / reset) and
 * verification (login). The password itself never appears in a log statement anywhere in this
 * class, hashed or not; only {@link PasswordCredential#getPasswordHash()} is ever persisted.
 */
@Service
public class PasswordCredentialService {

    private final PasswordCredentialRepository credentialRepository;
    private final PasswordEncoder passwordEncoder;

    public PasswordCredentialService(PasswordCredentialRepository credentialRepository, PasswordEncoder passwordEncoder) {
        this.credentialRepository = credentialRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public boolean hasCredential(Long userId) {
        return credentialRepository.existsByUser_Id(userId);
    }

    /** Used by both initial-setup completion and reset completion - creates the row if absent, replaces the hash if present. Caller is responsible for having already validated the raw password against {@link PasswordPolicy} and confirmed a valid, unexpired, unused token. */
    @Transactional
    public void setPassword(ApplicationUser user, String rawPassword) {
        PasswordPolicy.Result policyResult = PasswordPolicy.validate(rawPassword, rawPassword);
        if (policyResult != PasswordPolicy.Result.VALID) {
            throw new BusinessRuleViolationException("Password does not meet the minimum policy: " + policyResult);
        }
        String hash = passwordEncoder.encode(rawPassword);
        PasswordCredential credential = credentialRepository.findByUser_Id(user.getId()).orElse(null);
        if (credential == null) {
            credentialRepository.save(new PasswordCredential(user, hash));
        } else {
            credential.setPasswordHash(hash);
        }
    }

    /** True only if a credential exists AND it matches - never distinguishes the two to the caller (generic login failure requirement). */
    public boolean verify(Long userId, String rawPassword) {
        return credentialRepository.findByUser_Id(userId)
                .map(credential -> passwordEncoder.matches(rawPassword, credential.getPasswordHash()))
                .orElse(false);
    }
}
