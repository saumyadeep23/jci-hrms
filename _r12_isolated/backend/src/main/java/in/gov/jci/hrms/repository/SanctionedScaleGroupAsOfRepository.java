package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.SanctionedScaleGroupAsOf;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface SanctionedScaleGroupAsOfRepository extends JpaRepository<SanctionedScaleGroupAsOf, Long> {
    @Query("select s from SanctionedScaleGroupAsOf s where s.group.id=:groupId and s.effectiveStartDate <= :on and (s.effectiveEndDate is null or s.effectiveEndDate >= :on)")
    Optional<SanctionedScaleGroupAsOf> findEffective(@Param("groupId") Long groupId, @Param("on") LocalDate on);
    List<SanctionedScaleGroupAsOf> findByGroup_IdOrderByEffectiveStartDateDesc(Long groupId);
}
