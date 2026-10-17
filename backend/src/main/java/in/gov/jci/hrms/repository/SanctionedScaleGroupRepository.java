package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.SanctionedGroupStatus;
import in.gov.jci.hrms.entity.SanctionedScaleGroup;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface SanctionedScaleGroupRepository extends JpaRepository<SanctionedScaleGroup, Long> {

    boolean existsByGroupCode(String groupCode);

    Optional<SanctionedScaleGroup> findByGroupCode(String groupCode);

    @Query("""
        SELECT g FROM SanctionedScaleGroup g
        WHERE (:status IS NULL OR g.status = :status)
        ORDER BY g.groupCode ASC
        """)
    Page<SanctionedScaleGroup> search(@Param("status") SanctionedGroupStatus status, Pageable pageable);
}
