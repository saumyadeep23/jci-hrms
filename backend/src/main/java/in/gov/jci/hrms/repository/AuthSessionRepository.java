package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.AuthSession;
import in.gov.jci.hrms.entity.AuthSessionStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AuthSessionRepository extends JpaRepository<AuthSession, Long> {

    Optional<AuthSession> findByUser_IdAndStatus(Long userId, AuthSessionStatus status);

    /** Looked up by AuthSessionValidator via the JWT's own "jti" claim on every authenticated request (short-TTL cached - see its javadoc). */
    Optional<AuthSession> findBySessionTokenId(String sessionTokenId);
}
