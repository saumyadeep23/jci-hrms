package in.gov.jci.hrms.repository; import in.gov.jci.hrms.entity.TadaDaDurationSlab; import org.springframework.data.jpa.repository.JpaRepository; import java.util.*;
public interface TadaDaDurationSlabRepository extends JpaRepository<TadaDaDurationSlab,Long>{ List<TadaDaDurationSlab> findByPolicy_IdAndActiveTrue(Long policyId); List<TadaDaDurationSlab> findByPolicy_Id(Long policyId); }
