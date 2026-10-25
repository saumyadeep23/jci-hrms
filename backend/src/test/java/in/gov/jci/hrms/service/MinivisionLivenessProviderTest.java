package in.gov.jci.hrms.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MinivisionLivenessProvider exercised against a real loopback HTTP server standing in for the
 * local sidecar - covers a successful mocked workflow, timeout/unavailable, a malformed response,
 * out-of-bounds burst rejection WITHOUT a network call, and that frame bytes never reach a log line.
 */
class MinivisionLivenessProviderTest {

    private static final byte[] JPEG_FRAME = new byte[]{(byte) 0xFF, (byte) 0xD8, 7, 7, 7};
    private static final Long EMPLOYEE_ID = 42L;
    private static final Long DEVICE_ID = 10L;

    private HttpServer server;
    private AtomicInteger requestCount;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    private MinivisionLivenessProvider providerFor(com.sun.net.httpserver.HttpHandler handler, int readTimeoutMs) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        requestCount = new AtomicInteger();
        server.createContext("/v1/liveness/assess", exchange -> {
            requestCount.incrementAndGet();
            handler.handle(exchange);
        });
        server.start();

        MockEnvironment env = new MockEnvironment();
        env.setProperty("hrms.biometric.minivision.base-url", "http://127.0.0.1:" + server.getAddress().getPort());
        env.setProperty("hrms.biometric.minivision.connect-timeout-ms", "1000");
        env.setProperty("hrms.biometric.minivision.read-timeout-ms", String.valueOf(readTimeoutMs));
        env.setProperty("hrms.biometric.minivision.score-threshold", "0.90");
        return new MinivisionLivenessProvider(env);
    }

    private static void respondJson(com.sun.net.httpserver.HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private LivenessProvider.LivenessAssessmentRequest requestWithFrames(List<byte[]> frames) {
        List<Instant> timestamps = frames.stream().map(f -> Instant.now()).toList();
        return new LivenessProvider.LivenessAssessmentRequest(EMPLOYEE_ID, DEVICE_ID, "BLINK", UUID.randomUUID(), frames, timestamps);
    }

    @Test
    void liveAboveThreshold_passes() throws Exception {
        MinivisionLivenessProvider provider = providerFor(exchange -> respondJson(exchange, 200, "{\"live\":true,\"score\":0.95}"), 2000);

        LivenessProvider.LivenessResult result = provider.assess(requestWithFrames(List.of(JPEG_FRAME)));

        assertThat(result.passed()).isTrue();
        assertThat(requestCount.get()).isEqualTo(1);
    }

    @Test
    void liveButBelowThreshold_denies() throws Exception {
        MinivisionLivenessProvider provider = providerFor(exchange -> respondJson(exchange, 200, "{\"live\":true,\"score\":0.40}"), 2000);

        LivenessProvider.LivenessResult result = provider.assess(requestWithFrames(List.of(JPEG_FRAME)));

        assertThat(result.passed()).isFalse();
        assertThat(result.reasonCode()).isEqualTo("LIVENESS_FAILED_NOT_LIVE");
    }

    @Test
    void notLive_denies() throws Exception {
        MinivisionLivenessProvider provider = providerFor(exchange -> respondJson(exchange, 200, "{\"live\":false,\"score\":0.10}"), 2000);

        LivenessProvider.LivenessResult result = provider.assess(requestWithFrames(List.of(JPEG_FRAME)));

        assertThat(result.passed()).isFalse();
    }

    @Test
    void serverError_isReportedAsProviderUnavailable() throws Exception {
        MinivisionLivenessProvider provider = providerFor(exchange -> respondJson(exchange, 503, "down"), 2000);

        LivenessProvider.LivenessResult result = provider.assess(requestWithFrames(List.of(JPEG_FRAME)));

        assertThat(result.passed()).isFalse();
        assertThat(result.reasonCode()).isEqualTo("LIVENESS_PROVIDER_UNAVAILABLE");
    }

    @Test
    void malformedJson_isReportedAsProviderUnavailable() throws Exception {
        MinivisionLivenessProvider provider = providerFor(exchange -> respondJson(exchange, 200, "{\"score\":\"nope\""), 2000);

        LivenessProvider.LivenessResult result = provider.assess(requestWithFrames(List.of(JPEG_FRAME)));

        assertThat(result.passed()).isFalse();
        assertThat(result.reasonCode()).isEqualTo("LIVENESS_PROVIDER_UNAVAILABLE");
    }

    @Test
    void slowServer_timesOut_isReportedAsProviderUnavailable() throws Exception {
        MinivisionLivenessProvider provider = providerFor(exchange -> {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            respondJson(exchange, 200, "{\"live\":true,\"score\":0.99}");
        }, 300);

        LivenessProvider.LivenessResult result = provider.assess(requestWithFrames(List.of(JPEG_FRAME)));

        assertThat(result.passed()).isFalse();
        assertThat(result.reasonCode()).isEqualTo("LIVENESS_PROVIDER_UNAVAILABLE");
    }

    @Test
    void tooManyFrames_isRejected_withoutCallingTheSidecarAtAll() throws Exception {
        MinivisionLivenessProvider provider = providerFor(exchange -> respondJson(exchange, 200, "{\"live\":true,\"score\":0.99}"), 2000);
        List<byte[]> nineFrames = java.util.stream.IntStream.range(0, 9).mapToObj(i -> JPEG_FRAME).toList();

        LivenessProvider.LivenessResult result = provider.assess(requestWithFrames(nineFrames));

        assertThat(result.passed()).isFalse();
        assertThat(result.reasonCode()).isEqualTo("LIVENESS_BURST_INVALID");
        assertThat(requestCount.get()).isZero();
    }

    @Test
    void nonImageFrame_isRejected_withoutCallingTheSidecarAtAll() throws Exception {
        MinivisionLivenessProvider provider = providerFor(exchange -> respondJson(exchange, 200, "{\"live\":true,\"score\":0.99}"), 2000);

        LivenessProvider.LivenessResult result = provider.assess(requestWithFrames(List.of("not-an-image".getBytes(StandardCharsets.UTF_8))));

        assertThat(result.passed()).isFalse();
        assertThat(result.reasonCode()).isEqualTo("LIVENESS_BURST_INVALID");
        assertThat(requestCount.get()).isZero();
    }

    @Test
    void successfulCall_neverLogsRawFrameBytes() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(MinivisionLivenessProvider.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            MinivisionLivenessProvider provider = providerFor(exchange -> respondJson(exchange, 200, "{\"live\":true,\"score\":0.95}"), 2000);

            provider.assess(requestWithFrames(List.of(JPEG_FRAME)));

            String frameMarker = Base64.getEncoder().encodeToString(JPEG_FRAME);
            for (ILoggingEvent event : appender.list) {
                assertThat(event.getFormattedMessage()).doesNotContain(frameMarker);
            }
        } finally {
            logger.detachAppender(appender);
        }
    }
}
