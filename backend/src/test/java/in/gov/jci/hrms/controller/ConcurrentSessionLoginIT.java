package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.AuthSession;
import in.gov.jci.hrms.entity.AuthSessionStatus;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.entity.UserAccountStatus;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.AuthSessionRepository;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.security.auth.PasswordCredentialService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Single-active-session policy (V248), exercised end-to-end through the real POST /api/auth/login
 * endpoint against the Testcontainers-backed database (see application-test.properties) - the
 * sequential case proves LoginAuthService's own up-front check; the concurrent case proves the
 * database-level backstop (ux_auth_sessions_one_active_per_user) that the up-front check alone
 * cannot guarantee under a true race.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ConcurrentSessionLoginIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 500_000) + 800_000);
    private static final String RAW_PASSWORD = "correct horse battery staple 2026";

    @Autowired private MockMvc mvc;
    @Autowired private EmployeeRepository employees;
    @Autowired private DepartmentRepository departments;
    @Autowired private DesignationRepository designations;
    @Autowired private ApplicationUserRepository users;
    @Autowired private AuthSessionRepository sessions;
    @Autowired private PasswordCredentialService credentialService;

    private ApplicationUser createActiveUserWithPassword() {
        int n = SEQ.incrementAndGet();
        Department dept = departments.save(new Department("CSL-D" + n, "Concurrent Session Dept " + n));
        Designation desig = designations.save(new Designation("CSL Officer " + n));
        String pan = "ZCSL" + (char) ('A' + n % 26) + String.format("%04d", n % 10000) + "Q";
        Employee employee = employees.save(new Employee("CSL" + n, Salutation.MR, "First" + n, "Last" + n, Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, pan, "CPFCSL" + n,
                "csl" + n + "@jcimail.in", "9" + String.format("%09d", n), LocalDate.of(2020, 1, 1), dept, desig));
        ApplicationUser user = users.save(new ApplicationUser(employee, "csl" + n + "@jcimail.in"));
        user.setStatus(UserAccountStatus.ACTIVE);
        user = users.save(user);
        credentialService.setPassword(user, RAW_PASSWORD);
        return user;
    }

    private String loginBody(String email) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + RAW_PASSWORD + "\"}";
    }

    @Test
    void secondValidLogin_isRejectedWhileFirstSessionRemainsActive() throws Exception {
        ApplicationUser user = createActiveUserWithPassword();
        String body = loginBody(user.getUsername());

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());

        assertThat(sessions.findByUser_IdAndStatus(user.getId(), AuthSessionStatus.ACTIVE)).isPresent();
    }

    @Test
    void logout_thenLoginAgain_succeeds() throws Exception {
        ApplicationUser user = createActiveUserWithPassword();
        String body = loginBody(user.getUsername());

        MvcResult firstLogin = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn();
        jakarta.servlet.http.Cookie sessionCookie = firstLogin.getResponse().getCookie(in.gov.jci.hrms.security.CookieBearerTokenResolver.COOKIE_NAME);
        assertThat(sessionCookie).isNotNull();

        // A second login is rejected while the first session is still active...
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());

        // ...but logging out (the same endpoint the automatic inactivity timeout calls) revokes
        // it, and a subsequent login succeeds again.
        mvc.perform(post("/api/auth/logout").cookie(sessionCookie)).andExpect(status().isNoContent());

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());

        assertThat(sessions.findByUser_IdAndStatus(user.getId(), AuthSessionStatus.ACTIVE)).isPresent();
    }

    @Test
    void staleBrowserHeartbeat_isRevokedBeforeReplacementLogin() throws Exception {
        ApplicationUser user = createActiveUserWithPassword();
        String body = loginBody(user.getUsername());

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        AuthSession stale = sessions.findByUser_IdAndStatus(user.getId(), AuthSessionStatus.ACTIVE).orElseThrow();
        Long staleId = stale.getId();
        ReflectionTestUtils.setField(stale, "lastActivityAt", Instant.now().minus(Duration.ofMinutes(3)));
        sessions.saveAndFlush(stale);

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());

        assertThat(sessions.findById(staleId).orElseThrow().getStatus()).isEqualTo(AuthSessionStatus.REVOKED);
        assertThat(sessions.findById(staleId).orElseThrow().getRevokedReason()).isEqualTo("BROWSER_HEARTBEAT_EXPIRED");
        assertThat(sessions.findByUser_IdAndStatus(user.getId(), AuthSessionStatus.ACTIVE).orElseThrow().getId())
                .isNotEqualTo(staleId);
    }

    @Test
    void concurrentValidLogins_onlyOneEverCreatesTheActiveSession() throws Exception {
        ApplicationUser user = createActiveUserWithPassword();
        String body = loginBody(user.getUsername());

        CountDownLatch bothReady = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<Integer> attempt = () -> {
            bothReady.countDown();
            go.await();
            MvcResult result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
            return result.getResponse().getStatus();
        };

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> first = pool.submit(attempt);
            Future<Integer> second = pool.submit(attempt);
            bothReady.await(5, TimeUnit.SECONDS);
            go.countDown();

            int statusA = first.get(15, TimeUnit.SECONDS);
            int statusB = second.get(15, TimeUnit.SECONDS);

            // Exactly one of the two simultaneous, otherwise-valid logins succeeds; the database's
            // own partial unique index is what guarantees this even if both passed LoginAuthService's
            // own up-front "does an active session already exist" check before either had committed.
            assertThat(List.of(statusA, statusB)).containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdown();
        }

        // findByUser_IdAndStatus returns a single Optional - Spring Data itself would throw
        // IncorrectResultSizeDataAccessException here if more than one ACTIVE row existed.
        assertThat(sessions.findByUser_IdAndStatus(user.getId(), AuthSessionStatus.ACTIVE)).isPresent();
    }
}
