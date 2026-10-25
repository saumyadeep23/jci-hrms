package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.MedicalClaimBillLineDocument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MedicalClaimBillLineDocumentRepository extends JpaRepository<MedicalClaimBillLineDocument, Long> {

    List<MedicalClaimBillLineDocument> findByBillLine_IdOrderByIdAsc(Long billLineId);

    Optional<MedicalClaimBillLineDocument> findByIdAndBillLine_Id(Long id, Long billLineId);

    void deleteByBillLine_Id(Long billLineId);
}
