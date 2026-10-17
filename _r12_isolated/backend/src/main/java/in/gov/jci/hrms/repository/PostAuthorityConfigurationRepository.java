package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PostAuthorityConfiguration;
import in.gov.jci.hrms.entity.PostAuthorityType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface PostAuthorityConfigurationRepository extends JpaRepository<PostAuthorityConfiguration, Long> {

    /** Full history for a post, newest first. */
    List<PostAuthorityConfiguration> findByPost_IdOrderByEffectiveFromDesc(Long postId);

    /**
     * The effective configuration(s) for a scope as of a business date, highest HoD precedence
     * first (nulls last, for the non-HOD types where precedence is unused).
     *
     * <p>Pass {@code null} for the two scope params that don't apply to {@code type}; the
     * relevant one selects, the other two are already guaranteed NULL in the data by the
     * V147 ck_authority_config_scope constraint, so matching them loosely never widens the result.
     */
    @Query("SELECT c FROM PostAuthorityConfiguration c WHERE c.authorityType = :type "
            + "AND (:departmentId IS NULL OR c.department.id = :departmentId) "
            + "AND (:regionalOfficeId IS NULL OR c.regionalOffice.id = :regionalOfficeId) "
            + "AND (:dpcId IS NULL OR c.dpc.id = :dpcId) "
            + "AND c.effectiveFrom <= :asOf AND (c.effectiveTo IS NULL OR c.effectiveTo >= :asOf) "
            + "AND c.deletedAt IS NULL "
            + "ORDER BY c.hodPrecedence ASC NULLS LAST, c.id ASC")
    List<PostAuthorityConfiguration> findEffective(@Param("type") PostAuthorityType type,
                                                    @Param("departmentId") Long departmentId,
                                                    @Param("regionalOfficeId") Long regionalOfficeId,
                                                    @Param("dpcId") Long dpcId,
                                                    @Param("asOf") LocalDate asOf);

    /** The current open-ended configuration for a scope, if any - used for pre-insert duplicate checks. */
    @Query("SELECT c FROM PostAuthorityConfiguration c WHERE c.authorityType = :type "
            + "AND (:departmentId IS NULL OR c.department.id = :departmentId) "
            + "AND (:regionalOfficeId IS NULL OR c.regionalOffice.id = :regionalOfficeId) "
            + "AND (:dpcId IS NULL OR c.dpc.id = :dpcId) "
            + "AND (:hodPrecedence IS NULL OR c.hodPrecedence = :hodPrecedence) "
            + "AND c.effectiveTo IS NULL AND c.deletedAt IS NULL")
    List<PostAuthorityConfiguration> findCurrentOpenEnded(@Param("type") PostAuthorityType type,
                                                           @Param("departmentId") Long departmentId,
                                                           @Param("regionalOfficeId") Long regionalOfficeId,
                                                           @Param("dpcId") Long dpcId,
                                                           @Param("hodPrecedence") Integer hodPrecedence);

    /** The current open-ended configuration for a given post + authority type (a post may hold DIRECTOR for several departments - each its own row). */
    List<PostAuthorityConfiguration> findByPost_IdAndAuthorityTypeAndEffectiveToIsNullAndDeletedAtIsNull(
            Long postId, PostAuthorityType type);

    Optional<PostAuthorityConfiguration> findByIdAndDeletedAtIsNull(Long id);

    /** All current (open-ended) configurations - register view, optionally filtered. */
    @Query("SELECT c FROM PostAuthorityConfiguration c WHERE c.effectiveTo IS NULL AND c.deletedAt IS NULL "
            + "AND (:type IS NULL OR c.authorityType = :type) "
            + "AND (:departmentId IS NULL OR c.department.id = :departmentId) "
            + "AND (:regionalOfficeId IS NULL OR c.regionalOffice.id = :regionalOfficeId) "
            + "AND (:dpcId IS NULL OR c.dpc.id = :dpcId) "
            + "AND (:postId IS NULL OR c.post.id = :postId) "
            + "ORDER BY c.authorityType ASC, c.hodPrecedence ASC NULLS LAST, c.id ASC")
    Page<PostAuthorityConfiguration> findCurrentRegister(@Param("type") PostAuthorityType type,
                                                          @Param("departmentId") Long departmentId,
                                                          @Param("regionalOfficeId") Long regionalOfficeId,
                                                          @Param("dpcId") Long dpcId,
                                                          @Param("postId") Long postId,
                                                          Pageable pageable);
}
