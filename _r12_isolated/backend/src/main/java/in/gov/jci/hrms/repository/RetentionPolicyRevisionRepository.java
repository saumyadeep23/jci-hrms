package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.RetentionPolicyRevision;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;
import java.util.Optional;
public interface RetentionPolicyRevisionRepository extends JpaRepository<RetentionPolicyRevision,Long> {
 @Query("select r from RetentionPolicyRevision r where r.retentionPolicy.id = :policyId and r.effectiveFrom <= :onDate and (r.effectiveTo is null or r.effectiveTo > :onDate) order by r.revisionNumber desc")
 Optional<RetentionPolicyRevision> findApplicable(@Param("policyId") Long policyId, @Param("onDate") LocalDate onDate);
 Optional<RetentionPolicyRevision> findTopByRetentionPolicyIdOrderByRevisionNumberDesc(Long retentionPolicyId);
}
