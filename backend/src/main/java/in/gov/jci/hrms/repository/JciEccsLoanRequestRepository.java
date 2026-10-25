package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.JciEccsLoanRequest;
import in.gov.jci.hrms.entity.JciEccsLoanRequestStatus;
import in.gov.jci.hrms.entity.JciEccsLoanRequestType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface JciEccsLoanRequestRepository extends JpaRepository<JciEccsLoanRequest, Long> {

    List<JciEccsLoanRequest> findByEmployeeIdOrderBySubmittedAtDesc(Long employeeId);

    List<JciEccsLoanRequest> findByStatusOrderBySubmittedAtDesc(JciEccsLoanRequestStatus status);

    List<JciEccsLoanRequest> findAllByOrderBySubmittedAtDesc();

    boolean existsByMember_IdAndRequestTypeAndProduct_IdAndStatus(Long memberId, JciEccsLoanRequestType requestType, Long productId,
                                                                    JciEccsLoanRequestStatus status);

    boolean existsByTargetLoan_IdAndStatus(Long targetLoanId, JciEccsLoanRequestStatus status);

    /** Pessimistic row lock before approve/reject/withdraw re-reads and mutates a request, mirroring
     * JciEccsLoanRepository.findByIdForUpdate. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM JciEccsLoanRequest r WHERE r.id = :id")
    Optional<JciEccsLoanRequest> findByIdForUpdate(@Param("id") Long id);

    @Query(value = "SELECT nextval('jcieccs_loan_request_seq')", nativeQuery = true)
    long nextRequestSequence();
}
