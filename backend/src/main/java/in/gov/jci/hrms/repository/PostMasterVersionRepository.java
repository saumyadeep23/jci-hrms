package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PostMasterVersion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PostMasterVersionRepository extends JpaRepository<PostMasterVersion, Long> {

    List<PostMasterVersion> findByPost_IdOrderByVersionNumberDesc(Long postId);

    @Query("SELECT COALESCE(MAX(v.versionNumber), 0) FROM PostMasterVersion v WHERE v.post.id = :postId")
    int findMaxVersionNumber(@Param("postId") Long postId);

    Optional<PostMasterVersion> findByPost_IdAndEffectiveToIsNull(Long postId);
}
