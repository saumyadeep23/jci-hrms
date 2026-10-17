package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PersonalFileSecurityIntake;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PersonalFileSecurityIntakeRepository extends JpaRepository<PersonalFileSecurityIntake, UUID> { }
