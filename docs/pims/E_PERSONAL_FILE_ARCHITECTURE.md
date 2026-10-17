# e-Personal File architecture (Phase 2C)

Phase 2C extends `EmployeeDocument` and the existing `DocumentStorageService`; it does not create a second physical document repository.

## Authorization model

Content access is the intersection of authenticated identity, DB-backed RBAC permission, personnel scope, document-type visibility rule, individual-document confidentiality, and document lifecycle state. A visibility rule is action-specific (`METADATA_VIEW`, `PREVIEW`, `DOWNLOAD`) and is not a role grant. Missing or malformed policy must fail closed.

Configuration authority is separate from content authority. `PERSONAL_FILE_*_ADMIN` permissions permit configuration only and never imply verification, preview, or download authority.

## Retention model

Retention policies are reusable, effective-dated configuration. A document must retain the applicable policy id/version when accepted so later policy edits do not rewrite history. Retention calculation is authoritative and non-destructive: expiry indicates disposition eligibility only. Legal or administrative hold blocks disposition. Automatic hard deletion is out of scope.

Existing employee-document rows remain legacy/unclassified, restricted, and without a newly-created visibility grant until explicitly governed.

## Verification and version lifecycle

`PERSONAL_FILE_VERIFY` is a distinct DB-backed business permission (V134). It is evaluated with the existing authoritative personnel-scope resolver against the document owner; unresolved REGION remains fail-closed. Configuration permissions and SYSTEM_ADMIN status do not imply it, and a self-service employee may not verify or reject their own document.

Only `PENDING -> VERIFIED` and `PENDING -> REJECTED` are permitted. The authenticated backend principal supplies the actor and decision time. The request supplies only an expected optimistic entity version plus safe remarks or a rejection reason. A stale expected version maps to the project's normal 409 conflict semantics. Each successful decision is safely audited without binary or vault material.

Every accepted document owns a server-generated logical-chain UUID and version number. Verification switches the verified version to current and supersedes a prior current version. Current UI capabilities are server-derived hints only: direct endpoints re-authorize every request.
