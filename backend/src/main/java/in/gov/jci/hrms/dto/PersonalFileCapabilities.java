package in.gov.jci.hrms.dto;

/** Server-derived UI hints; each endpoint always re-authorizes independently. */
public record PersonalFileCapabilities(boolean canViewMetadata, boolean canPreview, boolean canDownload,
                                       boolean canVerify, boolean canReject, boolean canUploadReplacement,
                                       boolean canViewVersionHistory) { }
