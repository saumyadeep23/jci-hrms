package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PasswordCredentialToken;
import in.gov.jci.hrms.entity.TokenPurpose;
import in.gov.jci.hrms.entity.TokenStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PasswordCredentialTokenRepository extends JpaRepository<PasswordCredentialToken, Long> {

    Optional<PasswordCredentialToken> findByTokenHash(String tokenHash);

    List<PasswordCredentialToken> findByUser_IdAndPurposeAndStatus(Long userId, TokenPurpose purpose, TokenStatus status);
}
