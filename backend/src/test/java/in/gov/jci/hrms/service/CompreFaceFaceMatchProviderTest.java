package in.gov.jci.hrms.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CompreFaceFaceMatchProvider exercised against a real loopback HTTP server (no vendor needed) -
 * covers the four fail-closed scenarios this feature's acceptance spec calls out: a successful
 * mocked provider workflow, timeout/unavailable, a malformed response, and that the raw probe image
 * bytes never reach a log line.
 */
class CompreFaceFaceMatchProviderTest {

    private static final byte[] JPEG_PROBE = new byte[]{(byte) 0xFF, (byte) 0xD8, 9, 9, 9, 9};
    private static final String PROBE_BASE64 = Base64.getEncoder().encodeToString(JPEG_PROBE);
    private static final Long EMPLOYEE_ID = 42L;

    private HttpServer server;
    private AtomicInteger requestCount;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    private CompreFaceFaceMatchProvider providerFor(String path, com.sun.net.httpserver.HttpHandler handler, int readTimeoutMs) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        requestCount = new AtomicInteger();
        server.createContext(path, exchange -> {
            requestCount.incrementAndGet();
            handler.handle(exchange);
        });
        server.start();

        MockEnvironment env = new MockEnvironment();
        env.setProperty("hrms.biometric.compreface.base-url", "http://127.0.0.1:" + server.getAddress().getPort());
        env.setProperty("hrms.biometric.compreface.api-key", "test-api-key");
        env.setProperty("hrms.biometric.compreface.connect-timeout-ms", "1000");
        env.setProperty("hrms.biometric.compreface.read-timeout-ms", String.valueOf(readTimeoutMs));
        return new CompreFaceFaceMatchProvider(new ObjectMapper(), env);
    }

    private static void respondJson(com.sun.net.httpserver.HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @Test
    void matchingSubjectAboveThreshold_isMatched() throws Exception {
        CompreFaceFaceMatchProvider provider = providerFor("/api/v1/recognition/recognize", exchange ->
                respondJson(exchange, 200, "{\"result\":[{\"subjects\":[{\"subject\":\"" + EMPLOYEE_ID + "\",\"similarity\":0.97}]}]}"), 2000);

        FaceTemplateService.Verification result = provider.match(EMPLOYEE_ID, PROBE_BASE64, new BigDecimal("0.85"));

        assertThat(result.result()).isEqualTo(FaceTemplateService.Result.MATCHED);
        assertThat(result.score()).isEqualByComparingTo("0.97");
        assertThat(requestCount.get()).isEqualTo(1);
    }

    @Test
    void differentSubjectOrBelowThreshold_isMismatch() throws Exception {
        CompreFaceFaceMatchProvider provider = providerFor("/api/v1/recognition/recognize", exchange ->
                respondJson(exchange, 200, "{\"result\":[{\"subjects\":[{\"subject\":\"999\",\"similarity\":0.97}]}]}"), 2000);

        FaceTemplateService.Verification result = provider.match(EMPLOYEE_ID, PROBE_BASE64, new BigDecimal("0.85"));

        assertThat(result.result()).isEqualTo(FaceTemplateService.Result.MISMATCH);
    }

    @Test
    void emptyResult_isMismatch_notTemplateMissing() throws Exception {
        CompreFaceFaceMatchProvider provider = providerFor("/api/v1/recognition/recognize", exchange -> respondJson(exchange, 200, "{\"result\":[]}"), 2000);

        FaceTemplateService.Verification result = provider.match(EMPLOYEE_ID, PROBE_BASE64, new BigDecimal("0.85"));

        assertThat(result.result()).isEqualTo(FaceTemplateService.Result.MISMATCH);
    }

    @Test
    void serverError_isReportedAsUnavailable_notAMismatch() throws Exception {
        CompreFaceFaceMatchProvider provider = providerFor("/api/v1/recognition/recognize", exchange -> respondJson(exchange, 500, "oops"), 2000);

        org.junit.jupiter.api.Assertions.assertThrows(FaceMatchProviderUnavailableException.class,
                () -> provider.match(EMPLOYEE_ID, PROBE_BASE64, new BigDecimal("0.85")));
    }

    @Test
    void malformedJson_isReportedAsUnavailable() throws Exception {
        CompreFaceFaceMatchProvider provider = providerFor("/api/v1/recognition/recognize", exchange -> respondJson(exchange, 200, "{not-json"), 2000);

        org.junit.jupiter.api.Assertions.assertThrows(FaceMatchProviderUnavailableException.class,
                () -> provider.match(EMPLOYEE_ID, PROBE_BASE64, new BigDecimal("0.85")));
    }

    @Test
    void slowServer_timesOut_isReportedAsUnavailable() throws Exception {
        CompreFaceFaceMatchProvider provider = providerFor("/api/v1/recognition/recognize", exchange -> {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            respondJson(exchange, 200, "{\"result\":[]}");
        }, 300);

        org.junit.jupiter.api.Assertions.assertThrows(FaceMatchProviderUnavailableException.class,
                () -> provider.match(EMPLOYEE_ID, PROBE_BASE64, new BigDecimal("0.85")));
    }

    @Test
    void nonImageProbe_isProbeInvalid_withoutCallingTheServerAtAll() throws Exception {
        CompreFaceFaceMatchProvider provider = providerFor("/api/v1/recognition/recognize", exchange -> respondJson(exchange, 200, "{\"result\":[]}"), 2000);
        String notAnImage = Base64.getEncoder().encodeToString("not-an-image".getBytes(StandardCharsets.UTF_8));

        FaceTemplateService.Verification result = provider.match(EMPLOYEE_ID, notAnImage, new BigDecimal("0.85"));

        assertThat(result.result()).isEqualTo(FaceTemplateService.Result.PROBE_INVALID);
        assertThat(requestCount.get()).isZero();
    }

    @Test
    void successfulCall_neverLogsTheRawProbeBytes() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(CompreFaceFaceMatchProvider.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            CompreFaceFaceMatchProvider provider = providerFor("/api/v1/recognition/recognize", exchange ->
                    respondJson(exchange, 200, "{\"result\":[{\"subjects\":[{\"subject\":\"" + EMPLOYEE_ID + "\",\"similarity\":0.97}]}]}"), 2000);

            provider.match(EMPLOYEE_ID, PROBE_BASE64, new BigDecimal("0.85"));

            String probeMarker = Base64.getEncoder().encodeToString(JPEG_PROBE);
            for (ILoggingEvent event : appender.list) {
                assertThat(event.getFormattedMessage()).doesNotContain(probeMarker);
            }
        } finally {
            logger.detachAppender(appender);
        }
    }
}
