package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.TerminalSettlement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface TerminalSettlementRepository extends JpaRepository<TerminalSettlement, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from TerminalSettlement s where s.id=:id")
    Optional<TerminalSettlement> findForUpdate(@Param("id") Long id);

    List<TerminalSettlement> findByEmployeeId(Long employeeId);

    /** Most recently generated settlement for an employee - generate() creates a new row each call rather than updating in place, so this is what "the" settlement means for preview/approve endpoints. */
    Optional<TerminalSettlement> findFirstByEmployeeIdOrderByCreatedAtDesc(Long employeeId);
}
