package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.TourRequest;
import in.gov.jci.hrms.entity.TourRequestStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TourRequestRepository extends JpaRepository<TourRequest, Long> {

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select t from TourRequest t where t.id = :id")
    Optional<TourRequest> findForUpdate(@org.springframework.data.repository.query.Param("id") Long id);
    @org.springframework.data.jpa.repository.Query(value = "select t.* from tour_requests t where t.deleted_at is null and exists (select 1 from jsonb_array_elements(cast(coalesce(t.route_json,'[]') as jsonb)) stage where stage->>'employeeId' = cast(:actor as text)) order by t.created_at desc", nativeQuery = true)
    List<TourRequest> findRoutedTo(@org.springframework.data.repository.query.Param("actor") Long actor);
    List<TourRequest> findByEmployeeIdOrderByCreatedAtDesc(Long employeeId);
    List<TourRequest> findByCurrentAssigneeIdAndStatusOrderBySubmittedAtAsc(Long employeeId, TourRequestStatus status);
    org.springframework.data.domain.Page<TourRequest> findByEmployeeId(Long employeeId, org.springframework.data.domain.Pageable pageable);
    @org.springframework.data.jpa.repository.Query(value = "select nextval('tour_request_ref_seq')", nativeQuery = true)
    long nextReference();

    Optional<TourRequest> findByRequestNumber(String requestNumber);

    List<TourRequest> findByEmployeeIdAndStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
            Long employeeId, TourRequestStatus status, LocalDate startDate, LocalDate endDate);
}
