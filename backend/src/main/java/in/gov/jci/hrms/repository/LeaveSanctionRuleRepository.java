package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.LeaveSanctionRule;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;
import java.util.List;
public interface LeaveSanctionRuleRepository extends JpaRepository<LeaveSanctionRule,Long> {
 @Query("select r from LeaveSanctionRule r where r.status='ACTIVE' and r.effectiveFrom<=:date and (r.effectiveTo is null or r.effectiveTo>=:date) order by r.priority desc")
 List<LeaveSanctionRule> findEffective(@Param("date") LocalDate date);
 List<LeaveSanctionRule> findAllByOrderByRuleCodeAscVersionDesc();
}
