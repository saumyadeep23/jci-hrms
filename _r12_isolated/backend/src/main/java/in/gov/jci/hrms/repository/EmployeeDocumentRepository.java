package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.EmployeeDocument;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface EmployeeDocumentRepository extends JpaRepository<EmployeeDocument, Long> {

    List<EmployeeDocument> findByEmployeeId(Long employeeId);
    List<EmployeeDocument> findByEmployeeIdAndDocumentTypeIsNotNullOrderByUploadedAtDesc(Long employeeId);
    List<EmployeeDocument> findByLogicalDocumentIdOrderByVersionNumberAsc(java.util.UUID logicalDocumentId);
    List<EmployeeDocument> findByLogicalDocumentIdOrderByVersionNumberDesc(java.util.UUID logicalDocumentId);
    java.util.Optional<EmployeeDocument> findByLogicalDocumentIdAndCurrentVersionTrue(java.util.UUID logicalDocumentId);
    boolean existsByLogicalDocumentIdAndVerificationStatus(java.util.UUID logicalDocumentId, in.gov.jci.hrms.entity.DocumentVerificationStatus verificationStatus);

    /** Serialises every lifecycle transition of one logical chain (replacement allocation, verify/reject) with a transaction-scoped advisory lock; callers then READ the chain with a fresh statement so rows committed while they waited are visible. The DB unique indexes remain the last line of defence. */
    @Query(value = "select 1 from (select pg_advisory_xact_lock(hashtextextended(cast(:chainId as text), 0))) l", nativeQuery = true)
    Integer lockChain(@Param("chainId") java.util.UUID chainId);
}
