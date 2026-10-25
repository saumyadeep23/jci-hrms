package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.MedicalInvoiceIdentity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface MedicalInvoiceIdentityRepository extends JpaRepository<MedicalInvoiceIdentity, Long> {

    @Query("select i from MedicalInvoiceIdentity i where i.canonicalKey = :canonicalKey and i.releasedAt is null")
    Optional<MedicalInvoiceIdentity> findActiveByCanonicalKey(@Param("canonicalKey") String canonicalKey);

    Optional<MedicalInvoiceIdentity> findByClaimDocument_Id(Long claimDocumentId);
}
