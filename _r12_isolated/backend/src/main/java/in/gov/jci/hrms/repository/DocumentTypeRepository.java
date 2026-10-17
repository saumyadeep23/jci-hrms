package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.DocumentType;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface DocumentTypeRepository extends JpaRepository<DocumentType,Long>{
 boolean existsByCodeIgnoreCase(String code);
 Optional<DocumentType> findByCodeIgnoreCaseAndActiveTrue(String code);
}
