package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.OfflinePunchSync;
import in.gov.jci.hrms.dto.PunchOutcome;
import in.gov.jci.hrms.dto.PunchSubmission;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.MobilePunchRepository;
import in.gov.jci.hrms.repository.RegisteredDeviceRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The punch pipeline against a real PostgreSQL: idempotency + duplicate protection (including simultaneous punches), server-side device binding, face verification (enrolment ->
 * comparison -> threshold -> accept/reject), inactive employees, clock trust (flags, never rewritten), the identity cache, and the offline sync (out of order, partial batch failure,
 * revoked device, duplicate retry). All data is synthetic; policy switches are restored after each test.
 */
@SpringBootTest
class PunchPipelineIT extends LeavePolicyFixture {
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final LocalDate DAY = LocalDate.of(2019, 6, 11);   // a Tuesday inside the (never finalised) June-2019 period

    @Autowired PunchSubmissionService submission; @Autowired AttendancePolicyService policyService; @Autowired OfflinePunchSyncService sync; @Autowired FaceTemplateService faces;
    @Autowired AttendanceIdentityService identity; @Autowired RegisteredDeviceRepository devices; @Autowired MobilePunchRepository punches; @Autowired AttendanceAggregationService aggregation;

    @AfterEach void restorePolicy() {
        jdbc.update("update attendance_engine_policy set policy_value = 'false' where policy_key in ('FACE_VERIFICATION_REQUIRED','DEVICE_BINDING_REQUIRED')");
    }

    private void policy(String key, String value) { jdbc.update("update attendance_engine_policy set policy_value = ? where policy_key = ?", value, key); }

    private static Instant ist(LocalDate d, int h, int m) { return d.atTime(h, m).atZone(IST).toInstant(); }

    private PunchSubmission sub(UUID key, Instant at, PunchType type, String device, Long sequence, String probe) {
        return new PunchSubmission(key, at, type, new BigDecimal("28.6139"), new BigDecimal("77.2090"), new BigDecimal("5"), device, null, sequence, 330, probe);
    }

    private PunchOutcome offline(Employee e, PunchSubmission s) { return submission.submit(e.getId(), s, true, policyService.current()); }

    private RegisteredDevice device(Employee owner, String identifier, boolean approved) {
        RegisteredDevice d = devices.saveAndFlush(new RegisteredDevice(owner, "test phone", DeviceType.ANDROID_MOBILE, identifier, "android"));
        if (approved) { d.approve(approver, Instant.now()); d = devices.saveAndFlush(d); }
        return d;
    }

    private static float[] vector(long seed) { Random r = new Random(seed); float[] v = new float[128]; for (int i = 0; i < v.length; i++) v[i] = r.nextFloat() - 0.5f; return v; }

    // ---- idempotency + duplicates ---------------------------------------------------------------------------------------------------------------

    @Test void sameClientKeyIsIdempotent_aRetryAfterAcceptedNeverCreatesASecondPunch() {
        Employee e = regular("PP1", Gender.MALE);
        UUID key = UUID.randomUUID();
        PunchOutcome first = offline(e, sub(key, ist(DAY, 9, 30), PunchType.IN, null, null, null));
        PunchOutcome retry = offline(e, sub(key, ist(DAY, 9, 30), PunchType.IN, null, null, null));
        assertThat(first.status()).isEqualTo(PunchOutcome.Status.ACCEPTED);
        assertThat(retry.status()).isEqualTo(PunchOutcome.Status.DUPLICATE_IGNORED);
        assertThat(retry.punch().getId()).isEqualTo(first.punch().getId());
        assertThat(count("select count(*) from mobile_punches where employee_id = ?", e.getId())).isEqualTo(1);
        // the same instant + type under a NEW key is caught by the duplicate window / the database unique index
        assertThat(offline(e, sub(UUID.randomUUID(), ist(DAY, 9, 30), PunchType.IN, null, null, null)).status()).isEqualTo(PunchOutcome.Status.DUPLICATE_IGNORED);
        assertThat(offline(e, sub(UUID.randomUUID(), ist(DAY, 9, 30).plusSeconds(20), PunchType.IN, null, null, null)).status()).isEqualTo(PunchOutcome.Status.DUPLICATE_IGNORED);
        assertThat(count("select count(*) from mobile_punches where employee_id = ?", e.getId())).isEqualTo(1);
        // the database itself refuses a duplicate key, whatever the application does
        assertThatThrownBy(() -> jdbc.update("insert into mobile_punches (employee_id, punch_time, punch_type, latitude, longitude, is_within_geofence, review_status, client_uuid) "
                + "values (?, ?, 'IN', 1, 1, true, 'VALID', ?)", e.getId(), java.sql.Timestamp.from(ist(DAY, 11, 0)), key)).hasMessageContaining("uq_mobile_punches_client_uuid");
    }

    @Test void simultaneousRetriesAndSimultaneousPunches_exactlyOneRowPerEvent_dailyResultSeesAll() throws Exception {
        Employee e = regular("PP2", Gender.MALE);
        UUID key = UUID.randomUUID();
        ExecutorService pool = Executors.newFixedThreadPool(6);
        List<Callable<PunchOutcome>> same = new ArrayList<>();
        for (int i = 0; i < 4; i++) same.add(() -> offline(e, sub(key, ist(DAY, 9, 35), PunchType.IN, null, null, null)));
        List<PunchOutcome> outcomes = new ArrayList<>();
        for (Future<PunchOutcome> f : pool.invokeAll(same)) outcomes.add(f.get());
        assertThat(outcomes.stream().filter(o -> o.status() == PunchOutcome.Status.ACCEPTED)).hasSize(1);
        assertThat(outcomes.stream().filter(o -> o.status() == PunchOutcome.Status.DUPLICATE_IGNORED)).hasSize(3);
        assertThat(count("select count(*) from mobile_punches where employee_id = ? and client_uuid = ?", e.getId(), key)).isEqualTo(1);

        // an IN and an OUT arriving at the very same moment: both accepted, and the daily result reflects BOTH
        List<Callable<PunchOutcome>> pair = List.of(() -> offline(e, sub(UUID.randomUUID(), ist(DAY.plusDays(1), 9, 30), PunchType.IN, null, null, null)),
                () -> offline(e, sub(UUID.randomUUID(), ist(DAY.plusDays(1), 18, 20), PunchType.OUT, null, null, null)));
        for (Future<PunchOutcome> f : pool.invokeAll(pair)) assertThat(f.get().status()).isEqualTo(PunchOutcome.Status.ACCEPTED);
        pool.shutdown();
        assertThat(jdbc.queryForObject("select detail_status from daily_attendance where employee_id = ? and attendance_date = ?", String.class, e.getId(), java.sql.Date.valueOf(DAY.plusDays(1)))).isEqualTo("PRESENT");
    }

    // ---- device identity ------------------------------------------------------------------------------------------------------------------------

    @Test void deviceIsTrustedOnlyWhenServerSideBoundToTheAuthenticatedEmployee() {
        Employee a = regular("PD1", Gender.MALE), b = regular("PD2", Gender.FEMALE);
        RegisteredDevice approved = device(a, "dev-a-" + seq, true), revoked = device(a, "dev-revoked-" + seq, true), pending = device(a, "dev-pending-" + seq, false);
        revoked.revoke(); devices.saveAndFlush(revoked);

        PunchOutcome ok = offline(a, sub(UUID.randomUUID(), ist(DAY, 9, 30), PunchType.IN, approved.getDeviceIdentifier(), 1L, null));
        assertThat(ok.status()).isEqualTo(PunchOutcome.Status.ACCEPTED);
        assertThat(ok.punch().getRegisteredDeviceId()).isEqualTo(approved.getId());

        PunchOutcome rev = offline(a, sub(UUID.randomUUID(), ist(DAY, 9, 31), PunchType.IN, revoked.getDeviceIdentifier(), 2L, null));
        assertThat(rev.status()).isEqualTo(PunchOutcome.Status.REJECTED); assertThat(rev.code()).isEqualTo("DEVICE_REVOKED");
        assertThat(jdbc.queryForObject("select review_status from mobile_punches where id = ?", String.class, rev.punch().getId())).as("evidence kept, never discarded").isEqualTo("REJECTED");
        assertThat(jdbc.queryForObject("select rejection_code from mobile_punches where id = ?", String.class, rev.punch().getId())).isEqualTo("DEVICE_REVOKED");

        policy("DEVICE_BINDING_REQUIRED", "true");
        assertThat(offline(a, sub(UUID.randomUUID(), ist(DAY, 9, 32), PunchType.IN, pending.getDeviceIdentifier(), 3L, null)).code()).isEqualTo("DEVICE_NOT_APPROVED");
        assertThat(offline(a, sub(UUID.randomUUID(), ist(DAY, 9, 33), PunchType.IN, "never-registered-" + seq, 4L, null)).code()).isEqualTo("DEVICE_NOT_REGISTERED");
        assertThat(offline(a, sub(UUID.randomUUID(), ist(DAY, 9, 34), PunchType.IN, null, null, null)).code()).isEqualTo("DEVICE_REQUIRED");
        // another employee's device id supplied by B is not B's device: refused, and nothing reveals it exists
        PunchOutcome stolen = offline(b, sub(UUID.randomUUID(), ist(DAY, 9, 30), PunchType.IN, approved.getDeviceIdentifier(), 1L, null));
        assertThat(stolen.status()).isEqualTo(PunchOutcome.Status.REJECTED); assertThat(stolen.code()).isEqualTo("DEVICE_NOT_REGISTERED");
        assertThat(count("select count(*) from mobile_punches where employee_id = ? and review_status <> 'REJECTED'", b.getId())).isZero();

        policy("DEVICE_BINDING_REQUIRED", "false");
        PunchOutcome unbound = offline(b, sub(UUID.randomUUID(), ist(DAY, 9, 40), PunchType.IN, "some-browser-" + seq, null, null));
        assertThat(unbound.status()).isEqualTo(PunchOutcome.Status.ACCEPTED);
        assertThat(unbound.punch().getSuspicionFlags()).contains("UNREGISTERED_DEVICE");
        assertThat(unbound.punch().getReviewStatus()).as("an unbound device is never trusted: it is flagged for review").isEqualTo(ReviewStatus.FLAGGED_FOR_REVIEW);
    }

    // ---- facial identity ------------------------------------------------------------------------------------------------------------------------

    @Test void faceVerification_enrolCompareThresholdAcceptReject_failSafe_noBiometricLeaks() {
        Employee e = regular("PF1", Gender.FEMALE);
        RegisteredDevice dev = device(e, "face-dev-" + seq, true);
        String template = FaceTemplateService.encode(vector(11)), other = FaceTemplateService.encode(vector(99));

        // missing template with verification required -> fail safe
        policy("FACE_VERIFICATION_REQUIRED", "true");
        assertThat(offline(e, sub(UUID.randomUUID(), ist(DAY, 9, 30), PunchType.IN, dev.getDeviceIdentifier(), null, null)).code()).isEqualTo("FACE_TEMPLATE_MISSING");
        assertThat(offline(e, sub(UUID.randomUUID(), ist(DAY, 9, 31), PunchType.IN, dev.getDeviceIdentifier(), null, template)).code()).isEqualTo("FACE_TEMPLATE_MISSING");
        // malformed enrolment / probe never produce a match
        assertThatThrownBy(() -> identity.enrolOwn(e.getId(), "%%%not-a-template%%%", "model-x")).hasMessageContaining("FACE_TEMPLATE_INVALID");
        assertThatThrownBy(() -> identity.enrolOwn(e.getId(), template, " ")).hasMessageContaining("FACE_MODEL_REQUIRED");

        assertThat(identity.enrolOwn(e.getId(), template, "model-x").templateVersion()).isEqualTo(1);
        assertThat(identity.statusOwn(e.getId()).enrolled()).isTrue();
        PunchOutcome matched = offline(e, sub(UUID.randomUUID(), ist(DAY, 9, 32), PunchType.IN, dev.getDeviceIdentifier(), null, template));
        assertThat(matched.status()).isEqualTo(PunchOutcome.Status.ACCEPTED);
        assertThat(matched.punch().getVerificationResult()).isEqualTo("MATCHED");
        assertThat(matched.punch().getVerificationScore()).isGreaterThanOrEqualTo(new BigDecimal("0.85"));
        PunchOutcome mismatch = offline(e, sub(UUID.randomUUID(), ist(DAY, 9, 33), PunchType.OUT, dev.getDeviceIdentifier(), null, other));
        assertThat(mismatch.code()).isEqualTo("FACE_MISMATCH");
        assertThat(jdbc.queryForObject("select verification_result from mobile_punches where id = ?", String.class, mismatch.punch().getId())).isEqualTo("MISMATCH");
        assertThat(offline(e, sub(UUID.randomUUID(), ist(DAY, 9, 34), PunchType.OUT, dev.getDeviceIdentifier(), null, null)).code()).as("required, none supplied").isEqualTo("FACE_VERIFICATION_REQUIRED");
        assertThat(offline(e, sub(UUID.randomUUID(), ist(DAY, 9, 35), PunchType.OUT, dev.getDeviceIdentifier(), null, "garbage")).code()).isEqualTo("FACE_PROBE_INVALID");

        // when verification is NOT required a punch without a probe is accepted (flagged), but a probe that IS supplied must still match
        policy("FACE_VERIFICATION_REQUIRED", "false");
        PunchOutcome noProbe = offline(e, sub(UUID.randomUUID(), ist(DAY, 10, 0), PunchType.OUT, dev.getDeviceIdentifier(), null, null));
        assertThat(noProbe.status()).isEqualTo(PunchOutcome.Status.ACCEPTED); assertThat(noProbe.punch().getVerificationResult()).isEqualTo("NOT_PERFORMED");
        assertThat(offline(e, sub(UUID.randomUUID(), ist(DAY, 10, 1), PunchType.OUT, dev.getDeviceIdentifier(), null, other)).code()).isEqualTo("FACE_MISMATCH");

        // re-enrolment replaces the template (one ACTIVE, history kept); a revoked template fails safe again
        assertThat(identity.enrolOwn(e.getId(), other, "model-y").templateVersion()).isEqualTo(2);
        assertThat(count("select count(*) from employee_face_templates where employee_id = ? and status = 'ACTIVE'", e.getId())).isEqualTo(1);
        assertThat(count("select count(*) from employee_face_templates where employee_id = ?", e.getId())).isEqualTo(2);
        assertThat(identity.revoke(e.getEmployeeCode(), approver.getId(), "device lost")).isTrue();
        assertThat(identity.statusOwn(e.getId()).enrolled()).isFalse();
        policy("FACE_VERIFICATION_REQUIRED", "true");
        assertThat(offline(e, sub(UUID.randomUUID(), ist(DAY, 10, 2), PunchType.OUT, dev.getDeviceIdentifier(), null, other)).code()).isEqualTo("FACE_TEMPLATE_MISSING");

        // nothing biometric anywhere except the enrolled template row: not on the punch, not in the audit trail, not in the response
        assertThat(java.util.Arrays.stream(in.gov.jci.hrms.dto.MobilePunchResponse.class.getRecordComponents()).map(c -> c.getName().toLowerCase())).noneMatch(n -> n.contains("template") || n.contains("probe") || n.contains("face"));
        assertThat(count("select count(*) from attendance_audit_events where detail like ? or detail like ?", "%" + template.substring(0, 24) + "%", "%" + other.substring(0, 24) + "%")).isZero();
    }

    @Test void identityCache_ownApprovedDeviceOnly_minimumData_revocationStopsIt() {
        Employee a = regular("PC1", Gender.MALE), b = regular("PC2", Gender.FEMALE);
        RegisteredDevice mine = device(a, "cache-dev-" + seq, true), pending = device(a, "cache-pending-" + seq, false);
        identity.enrolOwn(a.getId(), FaceTemplateService.encode(vector(5)), "model-x");
        var cache = identity.issueCache(a.getId(), mine.getDeviceIdentifier());
        assertThat(cache.templateVersion()).isEqualTo(1);
        assertThat(cache.cacheVersion()).isEqualTo("t1-d" + mine.getId());
        assertThat(cache.expiresAt()).isAfter(cache.issuedAt().plusSeconds(71 * 3600L)).isBefore(cache.issuedAt().plusSeconds(73 * 3600L));   // IDENTITY_CACHE_TTL_HOURS = 72
        assertThat(java.util.Arrays.stream(cache.getClass().getRecordComponents()).map(c -> c.getName())).doesNotContain("employeeId", "employeeCode");
        assertThatThrownBy(() -> identity.issueCache(a.getId(), pending.getDeviceIdentifier())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> identity.issueCache(b.getId(), mine.getDeviceIdentifier())).as("another employee cannot obtain a cache through my device").isInstanceOf(AccessDeniedException.class);
        mine.revoke(); devices.saveAndFlush(mine);
        assertThatThrownBy(() -> identity.issueCache(a.getId(), mine.getDeviceIdentifier())).isInstanceOf(AccessDeniedException.class);
        identity.enrolOwn(a.getId(), FaceTemplateService.encode(vector(6)), "model-x");
        RegisteredDevice fresh = device(a, "cache-dev2-" + seq, true);
        assertThat(identity.issueCache(a.getId(), fresh.getDeviceIdentifier()).cacheVersion()).as("a new template version changes the cache key").isEqualTo("t2-d" + fresh.getId());
    }

    // ---- inactive employee, clock trust ---------------------------------------------------------------------------------------------------------

    @Test void inactiveEmployeeAndClockTrust_refusedOrFlagged_neverRewritten() {
        Employee gone = regular("PI1", Gender.MALE);
        jdbc.update("update employees set status = 'RESIGNED' where id = ?", gone.getId());
        PunchOutcome inactive = offline(gone, sub(UUID.randomUUID(), ist(DAY, 9, 30), PunchType.IN, null, null, null));
        assertThat(inactive.status()).isEqualTo(PunchOutcome.Status.REJECTED); assertThat(inactive.code()).isEqualTo("EMPLOYEE_INACTIVE");
        assertThat(count("select count(*) from mobile_punches where employee_id = ? and rejection_code = 'EMPLOYEE_INACTIVE'", gone.getId())).isEqualTo(1);

        Employee e = regular("PI2", Gender.MALE);
        Instant now = Instant.now();
        PunchOutcome ahead = offline(e, sub(UUID.randomUUID(), now.plusSeconds(7200), PunchType.IN, null, null, null));
        assertThat(ahead.code()).isEqualTo("CLIENT_CLOCK_AHEAD");
        PunchOutcome slightlyAhead = offline(e, sub(UUID.randomUUID(), now.plusSeconds(900), PunchType.IN, null, null, null));
        assertThat(slightlyAhead.status()).isEqualTo(PunchOutcome.Status.ACCEPTED); assertThat(slightlyAhead.punch().getSuspicionFlags()).contains("FUTURE_TIMESTAMP");
        Instant stale = now.minusSeconds(3600);
        PunchOutcome onlineStale = submission.submit(e.getId(), sub(UUID.randomUUID(), stale, PunchType.OUT, null, null, null), false, policyService.current());
        assertThat(onlineStale.punch().getSuspicionFlags()).contains("CLOCK_SKEW");
        assertThat(onlineStale.punch().getClockSkewSeconds()).isBetween(3590, 3700);
        assertThat(java.time.Duration.between(stale, punches.findById(onlineStale.punch().getId()).orElseThrow().getPunchTime()).abs()).as("the client timestamp is evidence and is never rewritten (only the database microsecond precision applies)").isLessThanOrEqualTo(java.time.Duration.ofNanos(1000));
        // evidence is immutable in the database
        assertThatThrownBy(() -> jdbc.update("update mobile_punches set punch_time = punch_time + interval '1 hour' where id = ?", onlineStale.punch().getId())).hasMessageContaining("PUNCH_EVIDENCE_IMMUTABLE");
        assertThatThrownBy(() -> jdbc.update("delete from mobile_punches where id = ?", inactive.punch().getId())).hasMessageContaining("PUNCH_EVIDENCE_IMMUTABLE");
    }

    // ---- offline sync -------------------------------------------------------------------------------------------------------------------------

    @Test void offlineBatch_outOfOrder_partialFailure_duplicateRetry_revokedDevice_stableOutcomes() {
        Employee e = regular("PS1", Gender.MALE);
        RegisteredDevice good = device(e, "sync-good-" + seq, true), bad = device(e, "sync-bad-" + seq, true);
        bad.revoke(); devices.saveAndFlush(bad);
        UUID out = UUID.randomUUID(), in = UUID.randomUUID(), viaRevoked = UUID.randomUUID();
        LocalDate day = DAY.plusDays(2);
        var events = List.of(
                new OfflinePunchSync.Event(out.toString(), ist(day, 18, 20), PunchType.OUT, new BigDecimal("28.6139"), new BigDecimal("77.2090"), new BigDecimal("5"), good.getDeviceIdentifier(), 12L, 330, null),   // the OUT arrives first
                new OfflinePunchSync.Event(in.toString(), ist(day, 9, 30), PunchType.IN, new BigDecimal("28.6139"), new BigDecimal("77.2090"), new BigDecimal("5"), good.getDeviceIdentifier(), 11L, 330, null),
                new OfflinePunchSync.Event(viaRevoked.toString(), ist(day, 12, 0), PunchType.IN, new BigDecimal("28.6139"), new BigDecimal("77.2090"), new BigDecimal("5"), bad.getDeviceIdentifier(), 13L, 330, null),
                new OfflinePunchSync.Event("not-a-uuid", ist(day, 12, 1), PunchType.IN, new BigDecimal("28.6139"), new BigDecimal("77.2090"), new BigDecimal("5"), null, null, 330, null));
        var response = sync.sync(e.getId(), new OfflinePunchSync.BatchRequest(events));

        assertThat(response.results()).extracting(OfflinePunchSync.EventResult::status).containsExactly("ACCEPTED", "ACCEPTED", "REJECTED", "REJECTED");
        assertThat(response.results().get(2).code()).isEqualTo("DEVICE_REVOKED");
        assertThat(response.results().get(3).code()).isEqualTo("CLIENT_UUID_INVALID");
        assertThat(response.accepted()).isEqualTo(2); assertThat(response.rejected()).isEqualTo(2);
        assertThat(response.cacheAction()).as("a revoked device must wipe its identity cache").isEqualTo("WIPE");
        assertThat(jdbc.queryForObject("select detail_status from daily_attendance where employee_id = ? and attendance_date = ?", String.class, e.getId(), java.sql.Date.valueOf(day))).isEqualTo("PRESENT");
        assertThat(jdbc.queryForObject("select in_time from daily_attendance where employee_id = ? and attendance_date = ?", java.sql.Timestamp.class, e.getId(), java.sql.Date.valueOf(day)).toInstant()).isEqualTo(ist(day, 9, 30));

        // the device retries the SAME batch (timeout after acceptance): duplicates, no new rows, and the rejected event keeps its stable outcome
        long rows = count("select count(*) from mobile_punches where employee_id = ?", e.getId());
        var retry = sync.sync(e.getId(), new OfflinePunchSync.BatchRequest(events.subList(0, 3)));
        assertThat(retry.results()).extracting(OfflinePunchSync.EventResult::status).containsExactly("DUPLICATE_IGNORED", "DUPLICATE_IGNORED", "DUPLICATE_IGNORED");
        assertThat(retry.results().get(0).punchId()).isEqualTo(response.results().get(0).punchId());
        assertThat(count("select count(*) from mobile_punches where employee_id = ?", e.getId())).isEqualTo(rows);
        assertThat(count("select count(*) from attendance_audit_events where event_type = 'OFFLINE_SYNC_BATCH' and subject_employee_id = ?", e.getId())).isEqualTo(2);
        assertThat(count("select count(*) from attendance_audit_events where event_type = 'PUNCH_REJECTED' and subject_employee_id = ? and actor_type = 'SYSTEM'", e.getId())).as("no principal in this test: the system process is the actor, never an employee").isGreaterThanOrEqualTo(1);
    }

    @Test void sequenceRegression_isFlagged_andAnOversizedBatchIsRefused() {
        Employee e = regular("PS2", Gender.MALE);
        RegisteredDevice d = device(e, "seq-dev-" + seq, true);
        LocalDate day = DAY.plusDays(3);
        var response = sync.sync(e.getId(), new OfflinePunchSync.BatchRequest(List.of(
                new OfflinePunchSync.Event(UUID.randomUUID().toString(), ist(day, 9, 0), PunchType.IN, new BigDecimal("28.6139"), new BigDecimal("77.2090"), new BigDecimal("5"), d.getDeviceIdentifier(), 10L, 330, null),
                new OfflinePunchSync.Event(UUID.randomUUID().toString(), ist(day, 10, 0), PunchType.OUT, new BigDecimal("28.6139"), new BigDecimal("77.2090"), new BigDecimal("5"), d.getDeviceIdentifier(), 9L, 330, null))));
        assertThat(response.accepted()).isEqualTo(2);
        assertThat(jdbc.queryForObject("select suspicion_flags from mobile_punches where id = ?", String.class, response.results().get(1).punchId())).contains("SEQUENCE_REGRESSION");
        policy("MAX_BATCH_SYNC_SIZE", "1");
        try {
            assertThatThrownBy(() -> sync.sync(e.getId(), new OfflinePunchSync.BatchRequest(List.of(
                    new OfflinePunchSync.Event(UUID.randomUUID().toString(), ist(day, 11, 0), PunchType.IN, new BigDecimal("1"), new BigDecimal("1"), new BigDecimal("1"), null, null, null, null),
                    new OfflinePunchSync.Event(UUID.randomUUID().toString(), ist(day, 12, 0), PunchType.OUT, new BigDecimal("1"), new BigDecimal("1"), new BigDecimal("1"), null, null, null, null)))))
                    .hasMessageContaining("BATCH_TOO_LARGE");
        } finally { policy("MAX_BATCH_SYNC_SIZE", "200"); }
    }
}
