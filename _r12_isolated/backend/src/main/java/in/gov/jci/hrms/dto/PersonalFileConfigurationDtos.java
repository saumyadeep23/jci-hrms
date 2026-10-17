package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.*;
import java.time.LocalDate;

public final class PersonalFileConfigurationDtos {
    private PersonalFileConfigurationDtos() { }
    public record DocumentTypeRequest(String code,String displayName,String category,String allowedMimeTypes,Long maxFileSizeBytes,boolean documentDateRequired,boolean effectiveDateRequired,boolean expiryDateApplicable,DocumentConfidentiality defaultConfidentiality,Long retentionPolicyId,Long version,Boolean versioningAllowed) { }
    public record DocumentTypeView(Long id,String code,String displayName,String category,String allowedMimeTypes,Long maxFileSizeBytes,boolean documentDateRequired,boolean effectiveDateRequired,boolean expiryDateApplicable,DocumentConfidentiality defaultConfidentiality,Long retentionPolicyId,boolean active,Long version,boolean versioningAllowed) { }
    public record VisibilityRequest(Long documentTypeId,DocumentActorClass actorClass,boolean metadataView,boolean preview,boolean download,Long version) { }
    public record VisibilityView(Long id,Long documentTypeId,String documentTypeCode,DocumentActorClass actorClass,boolean metadataView,boolean preview,boolean download,Long version) { }
    public record RetentionRequest(String code,String name,RetentionMode retentionMode,Integer retentionPeriod,RetentionUnit retentionUnit,RetentionBasis retentionBasis,LocalDate effectiveFrom,LocalDate effectiveTo,String description,Long version) { }
    public record RetentionView(Long id,String code,String name,RetentionMode retentionMode,Integer retentionPeriod,RetentionUnit retentionUnit,RetentionBasis retentionBasis,boolean active,LocalDate effectiveFrom,LocalDate effectiveTo,String description,Long version) { }
}
