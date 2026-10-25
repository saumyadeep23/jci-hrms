package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Configuration-driven {@link LivenessProvider} backed by a local inference sidecar wrapping the
 * <a href="https://github.com/minivision-ai/Silent-Face-Anti-Spoofing">Minivision
 * Silent-Face-Anti-Spoofing</a> model (see {@code docker/minivision/} for the sidecar contract and
 * setup instructions - this codebase does not download or bundle the model weights, see that
 * directory's README). Bean name {@code realLivenessProviderImpl} supersedes
 * {@link UnavailableLivenessProvider}'s {@code @ConditionalOnMissingBean(name=...)} guard, exactly
 * as that class's javadoc describes; off unless {@code hrms.biometric.minivision.enabled=true}.
 *
 * <p>Fails closed on anything other than an explicit, well-formed, above-threshold "live" verdict:
 * sidecar unreachable/timeout, non-2xx, malformed JSON, missing/null score, or score below
 * threshold all deny. Never logs frame bytes.
 */
@Component("realLivenessProviderImpl")
@Profile("!test")
@ConditionalOnProperty(prefix = "hrms.biometric.minivision", name = "enabled", havingValue = "true")
public class MinivisionLivenessProvider implements LivenessProvider {

    private static final Logger log = LoggerFactory.getLogger(MinivisionLivenessProvider.class);

    private final RestClient restClient;
    private final BigDecimal scoreThreshold;
    private final int minFrames;
    private final int maxFrames;

    public MinivisionLivenessProvider(Environment env) {
        String baseUrl = env.getProperty("hrms.biometric.minivision.base-url", "http://localhost:8001");
        int connectTimeoutMs = env.getProperty("hrms.biometric.minivision.connect-timeout-ms", Integer.class, 3000);
        int readTimeoutMs = env.getProperty("hrms.biometric.minivision.read-timeout-ms", Integer.class, 8000);
        this.scoreThreshold = new BigDecimal(env.getProperty("hrms.biometric.minivision.score-threshold", "0.90"));
        this.minFrames = env.getProperty("hrms.biometric.minivision.min-frames", Integer.class, BiometricCaptureLimits.MIN_LIVENESS_FRAMES);
        this.maxFrames = env.getProperty("hrms.biometric.minivision.max-frames", Integer.class, BiometricCaptureLimits.MAX_LIVENESS_FRAMES);

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(connectTimeoutMs);
        requestFactory.setReadTimeout(readTimeoutMs);
        this.restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    @Override
    public LivenessResult assess(LivenessAssessmentRequest request) {
        List<byte[]> frames = request.frames() == null ? List.of() : request.frames();
        List<Instant> timestamps = request.frameTimestamps() == null ? List.of() : request.frameTimestamps();
        if (frames.size() < minFrames || frames.size() > maxFrames || frames.size() != timestamps.size()) {
            return LivenessResult.deny("LIVENESS_BURST_INVALID");
        }
        for (byte[] frame : frames) {
            if (frame == null || frame.length == 0 || frame.length > BiometricCaptureLimits.MAX_FRAME_BYTES
                    || BiometricCaptureLimits.sniff(frame) == BiometricCaptureLimits.MediaType.UNKNOWN) {
                return LivenessResult.deny("LIVENESS_BURST_INVALID");
            }
        }

        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        for (int i = 0; i < frames.size(); i++) {
            final int index = i;
            body.add("frames", new ByteArrayResource(frames.get(i)) {
                @Override
                public String getFilename() {
                    return "frame-" + index + ".jpg";
                }
            });
        }
        body.add("challengeType", request.challengeType() == null ? "" : request.challengeType());
        body.add("sessionRef", request.sessionRef() == null ? "" : request.sessionRef().toString());

        long startedAt = System.nanoTime();
        JsonNode response;
        try {
            response = restClient.post()
                    .uri("/v1/liveness/assess")
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (ResourceAccessException timeoutOrConnect) {
            log.warn("Minivision sidecar unreachable for employeeId={}: {}", request.employeeId(), timeoutOrConnect.getMessage());
            return LivenessResult.deny("LIVENESS_PROVIDER_UNAVAILABLE");
        } catch (RestClientResponseException httpError) {
            log.warn("Minivision sidecar returned HTTP {} for employeeId={}", httpError.getStatusCode().value(), request.employeeId());
            return LivenessResult.deny("LIVENESS_PROVIDER_UNAVAILABLE");
        } catch (RuntimeException unexpected) {
            log.warn("Minivision sidecar call failed for employeeId={}: {}", request.employeeId(), unexpected.getMessage());
            return LivenessResult.deny("LIVENESS_PROVIDER_UNAVAILABLE");
        }
        long elapsedMs = (System.nanoTime() - startedAt) / 1_000_000;

        try {
            return interpret(request.employeeId(), response, elapsedMs);
        } catch (RuntimeException malformed) {
            log.warn("Minivision sidecar returned a malformed response for employeeId={}: {}", request.employeeId(), malformed.getMessage());
            return LivenessResult.deny("LIVENESS_PROVIDER_UNAVAILABLE");
        }
    }

    private LivenessResult interpret(Long employeeId, JsonNode response, long elapsedMs) {
        if (response == null || !response.hasNonNull("live") || !response.hasNonNull("score")) {
            log.info("Minivision liveness: malformed/incomplete response for employeeId={}, elapsedMs={}", employeeId, elapsedMs);
            return LivenessResult.deny("LIVENESS_PROVIDER_UNAVAILABLE");
        }
        boolean live = response.get("live").asBoolean(false);
        BigDecimal score = BigDecimal.valueOf(response.get("score").asDouble());
        boolean passed = live && score.compareTo(scoreThreshold) >= 0;
        log.info("Minivision liveness: employeeId={}, live={}, score={}, passed={}, elapsedMs={}", employeeId, live, score, passed, elapsedMs);
        return passed ? new LivenessResult(true, null) : LivenessResult.deny("LIVENESS_FAILED_NOT_LIVE");
    }
}
