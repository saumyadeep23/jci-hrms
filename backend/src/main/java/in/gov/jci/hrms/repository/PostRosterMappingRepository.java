package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PostRosterMapping;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface PostRosterMappingRepository extends JpaRepository<PostRosterMapping, Long> {

    /** The current active mapping for a post: open-ended and not deleted. */
    @Query("SELECT m FROM PostRosterMapping m WHERE m.post.id = :postId AND m.effectiveTo IS NULL AND m.deletedAt IS NULL")
    Optional<PostRosterMapping> findCurrentByPostId(@Param("postId") Long postId);

    /** Historical effective mapping as of a given date. */
    @Query("SELECT m FROM PostRosterMapping m WHERE m.post.id = :postId "
            + "AND m.effectiveFrom <= :asOf AND (m.effectiveTo IS NULL OR m.effectiveTo >= :asOf) "
            + "AND m.deletedAt IS NULL")
    Optional<PostRosterMapping> findByPostIdAsOf(@Param("postId") Long postId,
                                                  @Param("asOf") LocalDate asOf);

    /** Full history for a post, newest first. */
    @Query("SELECT m FROM PostRosterMapping m WHERE m.post.id = :postId AND m.deletedAt IS NULL ORDER BY m.effectiveFrom DESC")
    List<PostRosterMapping> findHistoryByPostId(@Param("postId") Long postId);

    /** All current mappings (open-ended), paginated — used for the roster register. */
    @Query("SELECT m FROM PostRosterMapping m WHERE m.effectiveTo IS NULL AND m.deletedAt IS NULL ORDER BY m.post.id ASC")
    Page<PostRosterMapping> findCurrentRegister(Pageable pageable);

    /** All mappings as of a date — for the as-of register. */
    @Query("SELECT m FROM PostRosterMapping m WHERE "
            + "m.effectiveFrom <= :asOf AND (m.effectiveTo IS NULL OR m.effectiveTo >= :asOf) "
            + "AND m.deletedAt IS NULL ORDER BY m.post.id ASC")
    Page<PostRosterMapping> findRegisterAsOf(@Param("asOf") LocalDate asOf, Pageable pageable);

    /** Establishment summary: count per category and status. */
    @Query("SELECT m.rosterCategory AS category, pm.vacancyStatus AS vacancyStatus, COUNT(pm.id) AS cnt "
            + "FROM PostRosterMapping m JOIN m.post pm "
            + "WHERE m.effectiveTo IS NULL AND m.deletedAt IS NULL AND pm.deletedAt IS NULL "
            + "GROUP BY m.rosterCategory, pm.vacancyStatus")
    List<Object[]> findEstablishmentSummaryCounts();
}
