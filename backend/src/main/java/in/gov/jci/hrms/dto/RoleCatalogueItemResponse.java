package in.gov.jci.hrms.dto;

import java.util.List;

/** Safe RBAC reference data; role authority remains defined by DB role_permissions. */
public record RoleCatalogueItemResponse(String roleCode, String description, boolean financialAuthority,
                                        List<String> applicableScopes, List<String> permissions) {}
