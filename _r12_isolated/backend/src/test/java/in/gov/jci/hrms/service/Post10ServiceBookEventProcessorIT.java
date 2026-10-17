package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MovementApprovalDto;
import in.gov.jci.hrms.dto.MovementSubmitDto;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeServiceBook;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.PostMovementEventConsumption;
import in.gov.jci.hrms.entity.PostMovementType;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeServiceBookRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.PostMovementEventConsumptionRepository;
import in.gov.jci.hrms.repository.PostMovementEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * POST-10 end-to-end: proves that an EFFECTIVE PostMovementEvent produces an EmployeeServiceBook
 * entry with correct fields, and that reprocessing the same event is idempotent, against the
 * isolated per-suite Testcontainers PostgreSQL — never the operational jcihrms database.
 */
@SpringBootTest
class Post10ServiceBookEventProcessorIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 300_000));

    @Autowired private PostMovementService movementService;
    @Autowired private Post10ServiceBookEventProcessor post10Processor;
    @Autowired private PostMovementEventRepository eventRepository;
    @Autowired private PostMovementEventConsumptionRepository consumptionRepository;
    @Autowired private EmployeeServiceBookRepository serviceBookRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private PostMasterRepository postMasterRepository;

    private Department dept;
    private Designation designation;
    private String token;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        token = "P10-" + n;
        dept = departmentRepository.save(new Department("D" + n, "Department " + token));
        designation = designationRepository.save(new Designation("Designation " + token));
    }

    private PostMaster vacantPost(String suffix) {
        return postMasterRepository.save(
                new PostMaster("PC-" + token + "-" + suffix, "Post " + suffix + " " + token, dept, designation, true));
    }

    private Employee employee(String suffix) {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee(token + "-" + suffix, "First" + suffix, "Last", suffix + "." + token + "@x.test",
                LocalDate.of(2020, 1, 1), dept, designation);
        e.setCpfAcNo("CPF" + n);
        e.setPanNumber("ABCTE" + String.format("%04d", n % 10000) + "F");
        return employeeRepository.save(e);
    }

    // ---------------------------------------------------------------- JOINING_POSTING end-to-end

    @Test
    void joiningPosting_effectiveMovement_writesServiceBookEntry() {
        PostMaster dest = vacantPost("DEST");
        Employee emp = employee("emp1");

        // Full maker-checker flow: createDraft → submit → approve (immediate effective date)
        var draft = movementService.createDraft(PostMovementType.JOINING_POSTING, emp.getId(), null, dest.getId(), "maker@jci");
        var submitted = movementService.submit(draft.id(),
                new MovementSubmitDto(PostMovementType.JOINING_POSTING, emp.getId(), null, dest.getId(),
                        LocalDate.now().minusDays(1), "ORD/" + token, LocalDate.now().minusDays(2), "Initial appointment", null),
                "maker@jci");

        movementService.approve(submitted.id(), new MovementApprovalDto(submitted.version(), "Approved"), "checker@jci");

        // Service book entry must be written
        List<EmployeeServiceBook> entries = serviceBookRepository.findByEmployeeIdOrderByEventDateAscIdAsc(emp.getId());
        assertThat(entries).hasSize(1);
        EmployeeServiceBook entry = entries.get(0);
        assertThat(entry.getEventType()).isEqualTo("POST_APPOINTMENT");
        assertThat(entry.getEventDate()).isEqualTo(LocalDate.now().minusDays(1));
        assertThat(entry.getOrderNumber()).isEqualTo("ORD/" + token);
        assertThat(entry.getDepartment()).isNotNull();
        assertThat(entry.getDepartment().getId()).isEqualTo(dept.getId());
        assertThat(entry.getDesignation()).isNotNull();
        assertThat(entry.getEventDescription()).contains("Post DEST " + token);
        assertThat(entry.isMigrated()).isFalse();
    }

    // ---------------------------------------------------------------- idempotency

    @Test
    void reprocessing_sameEffectiveEvent_doesNotCreateDuplicateServiceBookEntry() {
        PostMaster dest = vacantPost("DEST2");
        Employee emp = employee("emp2");

        var draft = movementService.createDraft(PostMovementType.JOINING_POSTING, emp.getId(), null, dest.getId(), "maker@jci");
        var submitted = movementService.submit(draft.id(),
                new MovementSubmitDto(PostMovementType.JOINING_POSTING, emp.getId(), null, dest.getId(),
                        LocalDate.now().minusDays(1), "ORD2/" + token, LocalDate.now().minusDays(2), "Appointment", null),
                "maker@jci");

        movementService.approve(submitted.id(), new MovementApprovalDto(submitted.version(), "Approved"), "checker@jci");

        // Find the EFFECTIVE event that was emitted
        Long empId = emp.getId();
        var effectiveEvent = eventRepository.findAll().stream()
                .filter(ev -> "EFFECTIVE".equals(ev.getEventType()) && empId.equals(ev.getEmployeeId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No EFFECTIVE event found for employee " + empId));

        // Process again — should be idempotent
        PostMovementEventConsumption secondResult = post10Processor.process(effectiveEvent.getId());
        assertThat(secondResult.getStatus()).isEqualTo("PROCESSED");

        // Still only one service book entry
        List<EmployeeServiceBook> entries = serviceBookRepository.findByEmployeeIdOrderByEventDateAscIdAsc(emp.getId());
        assertThat(entries).hasSize(1);
    }

    // ---------------------------------------------------------------- RELEASE uses source post

    @Test
    void release_effectiveMovement_writesPostReleaseEntryWithSourcePostDetails() {
        PostMaster src = vacantPost("SRC");
        Employee emp = employee("emp3");

        // First create a JOINING_POSTING to occupy src
        var joinDraft = movementService.createDraft(PostMovementType.JOINING_POSTING, emp.getId(), null, src.getId(), "maker@jci");
        var joinSubmitted = movementService.submit(joinDraft.id(),
                new MovementSubmitDto(PostMovementType.JOINING_POSTING, emp.getId(), null, src.getId(),
                        LocalDate.of(2024, 1, 1), "JOIN-ORD/" + token, LocalDate.of(2024, 1, 1), "Join", null),
                "maker@jci");
        movementService.approve(joinSubmitted.id(), new MovementApprovalDto(joinSubmitted.version(), "Approved"), "checker@jci");

        // Now release from src
        var relDraft = movementService.createDraft(PostMovementType.RELEASE, emp.getId(), src.getId(), null, "maker2@jci");
        var relSubmitted = movementService.submit(relDraft.id(),
                new MovementSubmitDto(PostMovementType.RELEASE, emp.getId(), src.getId(), null,
                        LocalDate.now().minusDays(1), "REL-ORD/" + token, LocalDate.now().minusDays(2), "Release", null),
                "maker2@jci");
        movementService.approve(relSubmitted.id(), new MovementApprovalDto(relSubmitted.version(), "Approved"), "checker2@jci");

        // POST_RELEASE entry should be written; department/designation from src
        List<EmployeeServiceBook> entries = serviceBookRepository.findByEmployeeIdOrderByEventDateAscIdAsc(emp.getId());
        // Two entries: one POST_APPOINTMENT from the joining, one POST_RELEASE from the release
        assertThat(entries).hasSize(2);
        EmployeeServiceBook releaseEntry = entries.stream()
                .filter(e -> "POST_RELEASE".equals(e.getEventType()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No POST_RELEASE entry found"));
        assertThat(releaseEntry.getDepartment().getId()).isEqualTo(dept.getId());
        assertThat(releaseEntry.getEventDescription()).contains("Post SRC " + token);
    }
}
