package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.InvitationStatus;
import in.gov.jci.hrms.entity.UserInvitation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

import java.util.List;
import java.util.Optional;

public interface UserInvitationRepository extends JpaRepository<UserInvitation, Long> {

    // Serialize activation before sending email; optimistic locking at commit is too late
    // to prevent two requests from mailing different password links.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<UserInvitation> findByTokenHashAndStatus(String tokenHash, InvitationStatus status);

    List<UserInvitation> findByUser_IdAndStatus(Long userId, InvitationStatus status);

    Optional<UserInvitation> findTopByUser_IdOrderByIssuedAtDesc(Long userId);
}
