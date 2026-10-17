package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.DocumentActorClass;
import in.gov.jci.hrms.entity.DocumentVisibilityRule;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DocumentVisibilityRuleRepository extends JpaRepository<DocumentVisibilityRule, Long> {
    Optional<DocumentVisibilityRule> findByDocumentTypeIdAndActorClass(Long documentTypeId, DocumentActorClass actorClass);
}
