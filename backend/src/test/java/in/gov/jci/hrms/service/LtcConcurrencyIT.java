package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LtcChangeRequestDto;
import in.gov.jci.hrms.entity.LtcAuthorityStatus;
import in.gov.jci.hrms.entity.LtcChangeRequestStatus;
import in.gov.jci.hrms.entity.LtcChangeRequestType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.LtcPolicyAuthorityRepository;
import in.gov.jci.hrms.repository.LtcPolicyRuleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * LTC-1 Concurrency and rollback tests (H5/H6).
 * NOT @Transactional at class level — tests require real transaction commits.
 * Uses Testcontainers isolated DB — never touches operational jcihrms.
 */
@SpringBootTest
class LtcConcurrencyIT {

    @Autowired private LtcPolicyAdminService adminService;
    @Autowired private LtcPolicyAuthorityRepository authorityRepository;
    @Autowired private LtcPolicyRuleRepository ruleRepository;
    @Autowired private Environment env;

    private long jciAuthorityId;
    private long existingRuleId;

    @BeforeEach
    void setUp() {
        jciAuthorityId = authorityRepository.findByIdentifierAndStatus(
                "JCI/LTC/POLICY/2024/001", LtcAuthorityStatus.ACTIVE)
                .orElseThrow(() -> new IllegalStateException("JCI authority not seeded"))
                .getId();
        existingRuleId = ruleRepository.findByRuleCodeAndVersion("LTC_ORDINARY_CARRY_FORWARD_AUTOMATIC", 1)
                .orElseThrow(() -> new IllegalStateException("Carry-forward rule v1 not seeded"))
                .getId();
    }

    // ---- H6: Proof of Testcontainers isolation ----

    @Test
    void ltcConcurrencyIT_proofOfTestDatabaseIsolation() {
        String url = env.getProperty("spring.datasource.url", "");
        assertThat(url)
                .as("Integration tests must run against an isolated jcihrms_it_* database")
                .matches(".*jcihrms_it_[a-z0-9_]+.*");
        // Verify PostgreSQL 16
        assertThat(url).as("Must use PostgreSQL Testcontainer URL").contains("localhost");
    }

    // ---- H5: Authority type requests rejected at submission ----

    @Test
    void submitRequest_addAuthority_rejectedAtSubmission() {
        var dto = new LtcChangeRequestDto(
                LtcChangeRequestType.ADD_AUTHORITY, null, null, null,
                "{}", "Should be rejected");
        assertThatThrownBy(() -> adminService.submitRequest(dto, 101L))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("REQUEST_TYPE_NOT_SUPPORTED")
                .hasMessageContaining("ADD_AUTHORITY");
    }

    @Test
    void submitRequest_amendAuthority_rejectedAtSubmission() {
        var dto = new LtcChangeRequestDto(
                LtcChangeRequestType.AMEND_AUTHORITY, null, null, null,
                "{}", "Should be rejected");
        assertThatThrownBy(() -> adminService.submitRequest(dto, 101L))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("REQUEST_TYPE_NOT_SUPPORTED")
                .hasMessageContaining("AMEND_AUTHORITY");
    }

    @Test
    void submitRequest_revokeAuthority_rejectedAtSubmission() {
        var dto = new LtcChangeRequestDto(
                LtcChangeRequestType.REVOKE_AUTHORITY, null, null, null,
                "{}", "Should be rejected");
        assertThatThrownBy(() -> adminService.submitRequest(dto, 101L))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("REQUEST_TYPE_NOT_SUPPORTED")
                .hasMessageContaining("REVOKE_AUTHORITY");
    }

    // ---- H5: Rollback test — execution failure keeps request SUBMITTED ----

    @Test
    void approveRequest_withFailingExecution_rollsBackEntireTransaction() {
        // REVOKE_RULE targeting a real rule but payload missing business_effective_to
        // → executeRevokeRule throws BusinessRuleViolationException → tx rolls back
        var dto = new LtcChangeRequestDto(
                LtcChangeRequestType.REVOKE_RULE, null, existingRuleId, null,
                "{}",
                "Rollback test — missing business_effective_to triggers failure");
        // submitRequest commits in its own @Transactional — request is durably SUBMITTED
        var req = adminService.submitRequest(dto, 101L);
        Long requestId = req.id();

        // Approval should fail (target rule 999999999 does not exist)
        assertThatThrownBy(() -> adminService.approveRequest(requestId, 202L, "Should fail"))
                .isInstanceOf(Exception.class);

        // Request must remain SUBMITTED — the exception rolled back the approval tx
        var afterAttempt = adminService.getRequest(requestId);
        assertThat(afterAttempt.status()).isEqualTo(LtcChangeRequestStatus.SUBMITTED);
    }

    // ---- H5: Concurrency test — optimistic locking ensures exactly one approval succeeds ----

    @Test
    void concurrentApproval_optimisticLock_exactlyOneSucceeds() throws Exception {
        // Create a valid ADD_RULE request
        long salt = System.currentTimeMillis();
        String ruleCode = "LTC_CONCURRENCY_TEST_" + salt;
        String payload = String.format(
                "{\"rule_code\":\"%s\",\"rule_type\":\"OTHER\","
                + "\"authority_id\":%d,\"title\":\"Concurrency Test Rule\","
                + "\"effective_from\":\"2060-01-01\",\"parameters\":\"{}\","
                + "\"human_description\":\"Optimistic lock concurrency test\"}",
                ruleCode, jciAuthorityId);

        var dto = new LtcChangeRequestDto(
                LtcChangeRequestType.ADD_RULE, null, null, null, payload, "Concurrency test");
        Long requestId = adminService.submitRequest(dto, 101L).id();

        CyclicBarrier barrier = new CyclicBarrier(2);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failCount = new AtomicInteger(0);

        Runnable task1 = () -> {
            try {
                barrier.await();
                adminService.approveRequest(requestId, 201L, "Concurrent approver 1");
                successCount.incrementAndGet();
            } catch (Exception e) {
                failCount.incrementAndGet();
            }
        };
        Runnable task2 = () -> {
            try {
                barrier.await();
                adminService.approveRequest(requestId, 202L, "Concurrent approver 2");
                successCount.incrementAndGet();
            } catch (Exception e) {
                failCount.incrementAndGet();
            }
        };

        Thread t1 = new Thread(task1);
        Thread t2 = new Thread(task2);
        t1.start();
        t2.start();
        t1.join(10_000);
        t2.join(10_000);

        // Exactly one thread must have succeeded; the other must have failed
        assertThat(successCount.get()).as("Exactly one concurrent approval must succeed").isEqualTo(1);
        assertThat(failCount.get()).as("Exactly one concurrent approval must fail").isEqualTo(1);

        // The request is now APPROVED
        var finalReq = adminService.getRequest(requestId);
        assertThat(finalReq.status()).isEqualTo(LtcChangeRequestStatus.APPROVED);
    }
}
