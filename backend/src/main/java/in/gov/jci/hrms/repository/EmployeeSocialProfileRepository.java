package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.EmployeeSocialProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface EmployeeSocialProfileRepository extends JpaRepository<EmployeeSocialProfile, Long> {

    Optional<EmployeeSocialProfile> findByEmployeeId(Long employeeId);

    /** UDID uniqueness: is this (already normalised) UDID recorded for anyone other than {@code employeeId}? */
    boolean existsByUdidAndEmployeeIdNot(String udid, Long employeeId);
}
