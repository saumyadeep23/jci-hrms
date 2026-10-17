package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PostCodeHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface PostCodeHistoryRepository extends JpaRepository<PostCodeHistory, Long> {

    List<PostCodeHistory> findByPost_IdOrderByEffectiveFromDesc(Long postId);

    Optional<PostCodeHistory> findByPost_IdAndCodeTypeAndCurrentTrue(Long postId, String codeType);

    boolean existsByCodeValueAndCodeType(String codeValue, String codeType);

    /** Closes the current BUSINESS code for a post before issuing a new one. */
    @Modifying
    @Query("UPDATE PostCodeHistory h SET h.current = false, h.effectiveTo = :closedOn "
            + "WHERE h.post.id = :postId AND h.codeType = 'BUSINESS' AND h.current = true")
    void closeCurrentBusinessCode(@Param("postId") Long postId, @Param("closedOn") LocalDate closedOn);
}
