package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PostScaleGroupAssignment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface PostScaleGroupAssignmentRepository extends JpaRepository<PostScaleGroupAssignment, Long> {

    List<PostScaleGroupAssignment> findByPost_IdOrderByEffectiveDateDesc(Long postId);

    @Query("""
            select a from PostScaleGroupAssignment a where a.post.id = :postId
              and a.effectiveDate <= :on
              and (a.effectiveEndDate is null or a.effectiveEndDate >= :on)
            """)
    Optional<PostScaleGroupAssignment> findEffectiveForPost(@Param("postId") Long postId, @Param("on") LocalDate on);

    Optional<PostScaleGroupAssignment> findFirstByPost_IdAndEffectiveDateGreaterThanOrderByEffectiveDateAsc(
            Long postId, LocalDate on);

    /**
     * All current (latest effective_date <= on) assignments for every post mapped to a group.
     * Uses a correlated subquery to get the latest-per-post row, which is valid JPQL.
     */
    @Query("""
            select a from PostScaleGroupAssignment a
            where a.group.id = :groupId
              and a.effectiveDate <= :on
              and (a.effectiveEndDate is null or a.effectiveEndDate >= :on)
              and a.effectiveDate = (
                  select max(a2.effectiveDate)
                  from PostScaleGroupAssignment a2
                  where a2.post.id = a.post.id
                    and a2.effectiveDate <= :on)
            """)
    List<PostScaleGroupAssignment> findCurrentForGroup(@Param("groupId") Long groupId,
                                                       @Param("on") LocalDate on);

    @Query("""
            select a from PostScaleGroupAssignment a join fetch a.post p join fetch a.group g
            where p.active = true and a.effectiveDate <= :on
              and (a.effectiveEndDate is null or a.effectiveEndDate >= :on)
            """)
    List<PostScaleGroupAssignment> findAllActiveEffectiveOn(@Param("on") LocalDate on);

    boolean existsByPost_Id(Long postId);

    @Query("""
            select count(p) from PostMaster p where p.active = true
              and not exists (select 1 from PostScaleGroupAssignment a where a.post = p
                  and a.effectiveDate <= :on
                  and (a.effectiveEndDate is null or a.effectiveEndDate >= :on))
            """)
    long countActiveUnmappedOn(@Param("on") LocalDate on);
}
