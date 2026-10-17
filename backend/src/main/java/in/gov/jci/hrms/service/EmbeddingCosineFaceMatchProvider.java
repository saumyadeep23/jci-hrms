package in.gov.jci.hrms.service;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/** Always registered - there is no vendor seam to supersede here, see {@link FaceMatchProvider}'s class javadoc. */
@Component
public class EmbeddingCosineFaceMatchProvider implements FaceMatchProvider {

    private final FaceTemplateService faceTemplateService;

    public EmbeddingCosineFaceMatchProvider(FaceTemplateService faceTemplateService) {
        this.faceTemplateService = faceTemplateService;
    }

    @Override
    public FaceTemplateService.Verification match(Long employeeId, String probeBase64, BigDecimal threshold) {
        return faceTemplateService.verify(employeeId, probeBase64, threshold);
    }
}
