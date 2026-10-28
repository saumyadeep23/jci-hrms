package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.RemittanceDuplicatePaymentException;
import in.gov.jci.hrms.entity.RemittanceExceptionStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RemittanceDuplicatePaymentExceptionRepository extends JpaRepository<RemittanceDuplicatePaymentException, Long> {

    boolean existsByItemIdAndStatus(Long itemId, RemittanceExceptionStatus status);

    List<RemittanceDuplicatePaymentException> findByItemIdOrderByDetectedAtDesc(Long itemId);

    /** Liability-wide freeze check (V275) - covers a released-and-recreated allocation's new item/attempts too, not just the item the conflict was first detected against. */
    boolean existsBySourceTypeAndSourceIdAndStatus(String sourceType, Long sourceId, RemittanceExceptionStatus status);

    List<RemittanceDuplicatePaymentException> findBySourceTypeAndSourceIdOrderByDetectedAtDesc(String sourceType, Long sourceId);

    List<RemittanceDuplicatePaymentException> findByStatusOrderByDetectedAtDesc(RemittanceExceptionStatus status);
}
