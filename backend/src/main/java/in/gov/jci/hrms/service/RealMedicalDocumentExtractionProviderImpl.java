package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * MED-12B: the real, self-hosted extraction provider - calls the loopback-only OCR microservice
 * in {@code ocr-service/} (PaddleOCR/PP-StructureV3, selected per the measured evaluation
 * recorded in docs/medical/MEDICAL_DOCUMENT_EXTRACTION_PROVIDER.md). Only registered as a bean
 * when {@code hrms.medical.extraction.local-ocr.enabled=true} - when that flag is unset or false
 * (the default), this bean does not exist, and {@link UnavailableMedicalDocumentExtractionProvider}
 * (whose {@code @ConditionalOnMissingBean(name = "realMedicalDocumentExtractionProviderImpl")}
 * only applies when this bean is absent) is what actually serves every request. Fails closed on
 * any ambiguity - a connection failure, timeout, non-2xx response, or malformed JSON all return
 * {@link ExtractionResult#unavailable}, never a fabricated value. The HTTP call to the service
 * only ever sends the document bytes already stored for this claim and its documentType/page
 * range - no other request content, and nothing is logged beyond status/timing.
 */
@Component("realMedicalDocumentExtractionProviderImpl")
@Profile("!test")
@ConditionalOnProperty(prefix = "hrms.medical.extraction.local-ocr", name = "enabled", havingValue = "true")
public class RealMedicalDocumentExtractionProviderImpl implements MedicalDocumentExtractionProvider {

    private static final Logger log = LoggerFactory.getLogger(RealMedicalDocumentExtractionProviderImpl.class);
    private static final String PROVIDER_CODE = "paddleocr_pp_structurev3";

    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public RealMedicalDocumentExtractionProviderImpl(
            @Value("${hrms.medical.extraction.local-ocr.base-url:http://127.0.0.1:8088}") String baseUrl,
            @Value("${hrms.medical.extraction.timeout-ms:10000}") long timeoutMs,
            ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        // The OCR service itself can take far longer than this per call (its own bounded worker-
        // process timeout is 150s, measured - see MEDICAL_DOCUMENT_EXTRACTION_PROVIDER.md) - the
        // generation service's own phase-2 Future.get(timeoutMs) is the real enforcement point;
        // this is a backstop, floored above the service's own bound, so a hung TCP connection
        // never blocks the extraction executor's thread pool indefinitely.
        requestFactory.setConnectTimeout((int) Math.min(timeoutMs, Integer.MAX_VALUE));
        requestFactory.setReadTimeout((int) Math.min(Math.max(timeoutMs, 160_000), Integer.MAX_VALUE));
        this.restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
        log.info("Medical document extraction configured against local OCR service at {}", baseUrl);
    }

    @Override
    public String providerCode() {
        return PROVIDER_CODE;
    }

    @Override
    public ExtractionResult extract(ExtractionRequest request) {
        try {
            String contentType = request.mimeType() != null ? request.mimeType() : MediaType.APPLICATION_OCTET_STREAM_VALUE;
            // The OCR service validates the multipart FILE PART's own Content-Type header (never
            // guessed from a filename extension) - must be set explicitly via HttpEntity, or Spring's
            // FormHttpMessageConverter would send octet-stream and the service would reject it (415).
            HttpHeaders fileHeaders = new HttpHeaders();
            fileHeaders.setContentType(MediaType.parseMediaType(contentType));
            HttpEntity<ByteArrayResource> filePart = new HttpEntity<>(new ByteArrayResource(request.fileBytes()) {
                @Override
                public String getFilename() {
                    return "document";
                }
            }, fileHeaders);

            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("file", filePart);
            body.add("documentType", request.documentType());
            if (request.pageStart() != null) {
                body.add("pageStart", request.pageStart());
            }
            if (request.pageEnd() != null) {
                body.add("pageEnd", request.pageEnd());
            }

            String responseBody = restClient.post()
                    .uri("/extract")
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(body)
                    .retrieve()
                    .body(String.class);

            return parseResponse(responseBody);
        } catch (Exception e) {
            // Fail closed on ANY ambiguity (connection refused, timeout, non-2xx, malformed body) -
            // never let an OCR-service problem surface as anything other than "unavailable."
            log.warn("Local OCR service call failed for document {}: {}", request.documentId(), e.getClass().getSimpleName());
            return ExtractionResult.unavailable("LOCAL_OCR_SERVICE_UNAVAILABLE");
        }
    }

    private ExtractionResult parseResponse(String json) {
        try {
            JsonNode root = objectMapper.readTree(json);
            boolean available = root.path("available").asBoolean(false);
            if (!available) {
                return ExtractionResult.unavailable(textOrNull(root, "reasonCode"));
            }

            List<ExtractedLine> lines = new ArrayList<>();
            for (JsonNode lineNode : root.path("lines")) {
                lines.add(new ExtractedLine(
                        textOrNull(lineNode, "itemName"),
                        decimalOrNull(lineNode, "quantity"),
                        textOrNull(lineNode, "unit"),
                        decimalOrNull(lineNode, "unitAmount"),
                        decimalOrNull(lineNode, "discountAmount"),
                        decimalOrNull(lineNode, "taxAmount"),
                        decimalOrNull(lineNode, "netAmount"),
                        lineNode.path("confidence").isMissingNode() ? null : lineNode.path("confidence").asDouble(),
                        stringList(lineNode.path("warningCodes")),
                        lineNode.path("possibleDeposit").asBoolean(false)));
            }

            return new ExtractionResult(
                    true,
                    PROVIDER_CODE,
                    textOrNull(root, "reasonCode"),
                    textOrNull(root, "providerName"),
                    dateOrNull(root, "documentDate"),
                    textOrNull(root, "invoiceNumber"),
                    decimalOrNull(root, "amount"),
                    root.path("overallConfidence").isMissingNode() ? null : root.path("overallConfidence").asDouble(),
                    textOrNull(root, "providerVersion"),
                    textOrNull(root, "patientNameOnDocument"),
                    textOrNull(root, "treatmentInfo"),
                    stringList(root.path("documentWarningCodes")),
                    lines);
        } catch (Exception e) {
            log.warn("Could not parse local OCR service response: {}", e.getClass().getSimpleName());
            return ExtractionResult.unavailable("MALFORMED_OCR_SERVICE_RESPONSE");
        }
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() ? null : value.asText();
    }

    private static BigDecimal decimalOrNull(JsonNode node, String field) {
        String text = textOrNull(node, field);
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(text);
        } catch (NumberFormatException e) {
            return null; // Never fabricate a number from unparseable text.
        }
    }

    private static LocalDate dateOrNull(JsonNode node, String field) {
        String text = textOrNull(node, field);
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static List<String> stringList(JsonNode arrayNode) {
        List<String> values = new ArrayList<>();
        if (arrayNode != null && arrayNode.isArray()) {
            arrayNode.forEach(n -> values.add(n.asText()));
        }
        return values;
    }
}
