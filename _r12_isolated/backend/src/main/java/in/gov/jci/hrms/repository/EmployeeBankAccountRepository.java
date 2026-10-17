package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.BankAccountStatus;
import in.gov.jci.hrms.entity.EmployeeBankAccount;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface EmployeeBankAccountRepository extends JpaRepository<EmployeeBankAccount, Long> {

    List<EmployeeBankAccount> findByEmployeeIdOrderByEffectiveFromDesc(Long employeeId);

    Optional<EmployeeBankAccount> findByEmployeeIdAndPrimaryDisbursalTrueAndStatus(Long employeeId, BankAccountStatus status);

    boolean existsByEmployeeIdAndStatus(Long employeeId, BankAccountStatus status);

    @Query("SELECT a FROM EmployeeBankAccount a WHERE "
            + "(:status IS NULL OR a.status = :status) AND "
            + "(:employeeId IS NULL OR a.employee.id = :employeeId) "
            + "ORDER BY a.createdAt DESC")
    Page<EmployeeBankAccount> search(@Param("status") BankAccountStatus status, @Param("employeeId") Long employeeId, Pageable pageable);
}
