package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;

/**
 * Configuration-driven {@link FaceMatchProvider} backed by a self-hosted
 * <a href="https://github.com/exadel-inc/CompreFace">CompreFace</a> Recognition service (see
 * {@code docker/compreface/docker-compose.yml} for a local instance). Off unless
 * {@code hrms.biometric.compreface.enabled=true} - {@link EmbeddingCosineFaceMatchProvider} remains
 * the only {@link FaceMatchProvider} bean (and therefore the one the gate uses) otherwise.
 *
 * <p><b>This is a deliberate, scoped departure from the "never an image" guarantee documented for
 * the default embedding path</b> (see docs/security/BIOMETRIC_DEVICE_GATE.md, new section on this
 * provider): CompreFace's Recognition API compares raw images, not pre-computed embeddings, so
 * enabling this provider means a raw probe image (the verify request's {@code faceProbeImageBase64}
 * field, see {@link #requiredProbeKind()}) transits from the mobile client, through this backend, to
 * the self-hosted CompreFace container - this backend decodes it only to validate size/media-type and
 * forwards it over the wire; it is NEVER written to disk, the database, or any log. Review the
 * compliance posture of enabling this (STQC/CERT-In, per CLAUDE.md) before turning it on outside dev.
 *
 * <p>Populating CompreFace's own face gallery (one "subject" per employee, keyed by
 * {@code employeeId.toString()}) is an operator step via CompreFace's own Admin UI/API today - this
 * class only queries {@code /api/v1/recognition/recognize}, it does not enrol faces into CompreFace.
 * A CompreFace employee with no enrolled subject and a genuinely new face are indistinguishable at
 * this API's response shape, so both resolve to {@code MISMATCH}, never {@code TEMPLATE_MISSING}.
 */
@Component
@Primary
@Profile("!test")
@ConditionalOnProperty(prefix = "hrms.biometric.compreface", name = "enabled", havingValue = "true")
public class CompreFaceFaceMatchProvider implements FaceMatchProvider {

    private static final Logger log = LoggerFactory.getLogger(CompreFaceFaceMatchProvider.class);

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String apiKey;

    public CompreFaceFaceMatchProvider(ObjectMapper objectMapper,
                                        org.springframework.core.env.Environment env) {
        this.objectMapper = objectMapper;
        String baseUrl = env.getProperty("hrms.biometric.compreface.base-url", "http://localhost:8000");
        this.apiKey = env.getProperty("hrms.biometric.compreface.api-key", "");
        int connectTimeoutMs = env.getProperty("hrms.biometric.compreface.connect-timeout-ms", Integer.class, 3000);
        int readTimeoutMs = env.getProperty("hrms.biometric.compreface.read-timeout-ms", Integer.class, 5000);

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(connectTimeoutMs);
        requestFactory.setReadTimeout(readTimeoutMs);
        this.restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    @Override
    public ProbeKind requiredProbeKind() {
        return ProbeKind.RAW_IMAGE;
    }

    @Override
    public FaceTemplateService.Verification match(Long employeeId, String probeBase64, BigDecimal threshold) {
        byte[] imageBytes = BiometricCaptureLimits.decodeBoundedImage(probeBase64, BiometricCaptureLimits.MAX_PROBE_IMAGE_BYTES);
        if (imageBytes == null) {
            return new FaceTemplateService.Verification(FaceTemplateService.Result.PROBE_INVALID, null);
        }
        if (apiKey == null || apiKey.isBlank()) {
            log.error("CompreFace mode is enabled but hrms.biometric.compreface.api-key is not configured");
            throw new FaceMatchProviderUnavailableException("CompreFace api-key not configured");
        }

        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", new ByteArrayResource(imageBytes) {
            @Override
            public String getFilename() {
                return "probe.jpg";
            }
        });

        long startedAt = System.nanoTime();
        JsonNode response;
        try {
            response = restClient.post()
                    .uri(uriBuilder -> uriBuilder.path("/api/v1/recognition/recognize")
                            .queryParam("limit", "1")
                            .queryParam("prediction_count", "1")
                            .queryParam("face_plugins", "")
                            .build())
                    .header("x-api-key", apiKey)
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (ResourceAccessException timeoutOrConnect) {
            log.warn("CompreFace unreachable for employeeId={}: {}", employeeId, timeoutOrConnect.getMessage());
            throw new FaceMatchProviderUnavailableException("CompreFace unreachable", timeoutOrConnect);
        } catch (RestClientResponseException httpError) {
            log.warn("CompreFace returned HTTP {} for employeeId={}", httpError.getStatusCode().value(), employeeId);
            throw new FaceMatchProviderUnavailableException("CompreFace HTTP " + httpError.getStatusCode().value(), httpError);
        } catch (RuntimeException unexpected) {
            log.warn("CompreFace call failed for employeeId={}: {}", employeeId, unexpected.getMessage());
            throw new FaceMatchProviderUnavailableException("CompreFace call failed", unexpected);
        }
        long elapsedMs = (System.nanoTime() - startedAt) / 1_000_000;

        try {
            return interpret(employeeId, response, threshold, elapsedMs);
        } catch (RuntimeException malformed) {
            log.warn("CompreFace returned a malformed response for employeeId={}: {}", employeeId, malformed.getMessage());
            throw new FaceMatchProviderUnavailableException("CompreFace malformed response", malformed);
        }
    }

    private FaceTemplateService.Verification interpret(Long employeeId, JsonNode response, BigDecimal threshold, long elapsedMs) {
        if (response == null || !response.hasNonNull("result") || !response.get("result").isArray() || response.get("result").isEmpty()) {
            log.info("CompreFace recognize: no face/result for employeeId={}, elapsedMs={}", employeeId, elapsedMs);
            return new FaceTemplateService.Verification(FaceTemplateService.Result.MISMATCH, null);
        }
        JsonNode subjects = response.get("result").get(0).get("subjects");
        if (subjects == null || !subjects.isArray() || subjects.isEmpty()) {
            log.info("CompreFace recognize: face detected but no gallery subject for employeeId={}, elapsedMs={}", employeeId, elapsedMs);
            return new FaceTemplateService.Verification(FaceTemplateService.Result.MISMATCH, null);
        }
        JsonNode best = subjects.get(0);
        String subjectLabel = best.path("subject").asText(null);
        BigDecimal similarity = best.hasNonNull("similarity") ? BigDecimal.valueOf(best.get("similarity").asDouble()) : null;
        boolean matched = similarity != null && similarity.compareTo(threshold) >= 0 && String.valueOf(employeeId).equals(subjectLabel);
        log.info("CompreFace recognize: employeeId={}, subject={}, similarity={}, matched={}, elapsedMs={}", employeeId, subjectLabel, similarity, matched, elapsedMs);
        return new FaceTemplateService.Verification(matched ? FaceTemplateService.Result.MATCHED : FaceTemplateService.Result.MISMATCH, similarity);
    }
}
