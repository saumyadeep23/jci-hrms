# Medical eligibility lookup correction — 25 October 2026

PostgreSQL logs confirmed HTTP 500 was caused by function lower(bytea) does not exist in the shared category lookup query. The page omitted a blank term; service normalization supplied null to a nullable concatenated text predicate. Database item_name remains varchar, not binary. The global query retry repeats failed requests once.

The repository now binds a non-null LIKE pattern: percent for blank/omitted/whitespace-only searches, or a lowercased partial-search pattern for named searches. Text matching is applied to lower(itemName), without lower() or concatenation around a nullable parameter.

The self-service controller now derives employee identity from authentication and resolves the designation-linked grade server-side, consistent with the existing medical admissibility engine. Caller-supplied gradeScaleId is no longer used by this endpoint. Results include that grade and universal rows, limited to selected category, ACTIVE status and effective dates in Asia/Kolkata. Missing grade returns universal rows only, without guessing another grade. The UI explains blank-search behavior.

Validation: MedicalRateMasterServiceTest passed 11/11 against isolated Testcontainers PostgreSQL, including blank/null/whitespace term, case-insensitive named search, wrong-grade exclusion, pending/future/expired/category filters, self grade resolution and missing identity. Frontend MedicalEligibilityLookupPage tests passed 4/4, including initial no-term results and clearing a search. No operational rate/claim records were changed. A backend restart/redeployment is needed to load the code; live authenticated browser verification was not performed.
