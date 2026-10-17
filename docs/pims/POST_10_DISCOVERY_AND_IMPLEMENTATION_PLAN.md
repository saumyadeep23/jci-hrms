# POST-10: e-Service Book Consumer for POST-07 Movement Events

**Status:** Implemented 2026-09-30. No new Flyway migration (V149 not required).

---

## 1. Next unimplemented P7 cross-engine contract

**Contract source:** P7_POST_MASTER_IMPLEMENTATION_SPEC.md §4.5 (PM-014), row "e-Service Book":

> Emit/read a post appointment, release, transfer and charge event with post code, title, location,
> effective date and order reference. Do not duplicate the incumbency ledger.

**Repository evidence that this is the next unimplemented contract:**
- POST-07 (V145): movement/incumbency workflow — DONE; emits `PostMovementEvent` rows on every lifecycle
  transition including `eventType = "EFFECTIVE"`.
- POST-08 (V147): authority resolver, leave/APAR/attendance routing integration — DONE.
- POST-09 (V148): independent per-consumer consumption ledger for EFFECTIVE events, first consumer
  `POST_09_PAYROLL_LEAVE` implemented but not yet triggered (standalone `@Service`, no wiring) — DONE.
- **e-Service Book consumer** — NOT implemented. `EmployeeServiceBook` and `EmployeeServiceBookService`
  exist; the POST-07 EFFECTIVE event exists; no consumer writes a service-book entry for a movement.
- Transfer/joining `postId` contract: spec §4.5 explicitly defers ("Until then, retain current exact-one
  tuple resolution"). Not eligible for POST-10.
- ePF/documents, Notifications, Recruitment/onboarding: all blocked by pending business decisions
  (P7 end-to-end report, 2026-09-26, GAP-03 — event catalogue, confidentiality, authoritative ownership
  not yet approved). Not eligible for POST-10.

---

## 2. POST-10 scope

| Attribute | Value |
|---|---|
| Spec contract | PM-014 e-Service Book |
| Trigger | POST-07 EFFECTIVE `PostMovementEvent` |
| Consumer code | `POST_10_SERVICE_BOOK` |
| Produced output | One `EmployeeServiceBook` row per EFFECTIVE movement |
| Schema change | None — all data fits existing `employee_service_book` columns |
| Migration | Not required (V149 not created) |
| New class | `Post10ServiceBookEventProcessor` |
| Wiring | Inline from `PostMovementService.processActivation()` after `emitEvent("EFFECTIVE")` |

### 2.1 Inclusions

All 7 `PostMovementType` values produce a service-book entry when the movement becomes EFFECTIVE:

| `PostMovementType` | `event_type` in service book | Relevant post |
|---|---|---|
| `JOINING_POSTING` | `POST_APPOINTMENT` | destination |
| `TRANSFER` | `POST_TRANSFER` | destination |
| `PROMOTION` | `POST_PROMOTION` | destination |
| `RELEASE` | `POST_RELEASE` | source |
| `ADDITIONAL_CHARGE` | `POST_ADDITIONAL_CHARGE` | destination |
| `ACTING` | `POST_ACTING` | destination |
| `LOOK_AFTER` | `POST_LOOK_AFTER` | destination |

The spec text "appointment, release, transfer and charge" maps to the 7 movement types
above. PROMOTION is subsumed under "transfer" in the spec vocabulary but is recorded
with its own distinct label so the employee's service book shows the career distinction.

### 2.2 Exclusions

- Pay data (`basicPay`, `daRate`, `grossAmount`) — deliberately left null; payroll is a separate
  consumer (POST-09 / `payroll_movement_inputs`). The spec makes no mention of pay in this event.
- `gradeScale` — not recorded; grade changes are payroll facts.
- Functional-role events (no movement event is emitted for FR assignments).
- Already-migrated service book entries (`is_migrated = true`) — not touched.

### 2.3 Field mapping

| `employee_service_book` column | Source |
|---|---|
| `employee_id` | `PostMovementEvent.employeeId` → `Employee` entity |
| `event_date` | `PostMovementEvent.effectiveDate` |
| `event_type` | `mapEventType(request.getMovementType())` (table above) |
| `order_number` | `PostMovementRequest.orderReference` |
| `order_date` | `PostMovementRequest.orderDate` |
| `department_id` | relevant post's `department` |
| `designation_id` | relevant post's `designation` |
| `regional_office_id` | relevant post's `regionalOffice` |
| `event_description` | `"{businessPostCode or postCode} — {postTitle}"` |
| `is_migrated` | `false` |
| everything else | null / default |

### 2.4 Idempotency

Uses the V148 `post_movement_event_consumptions` ledger: consumer code
`POST_10_SERVICE_BOOK`, idempotency key `"POST_10_SERVICE_BOOK:event:{eventId}"`.
A replayed `process(eventId)` call finds the existing PROCESSED row and returns early
without writing a second service-book entry.

### 2.5 Authoritative data source

`PostMovementEvent` + linked `PostMovementRequest` + `PostMaster` (destination or source
post, resolved via the already-loaded lazy associations). No external dependency added.

---

## 3. Business decisions

**No blocking business decisions.** All required choices are either directly specified in §4.5 or
derivable from existing code with no ambiguity:

| Decision | Resolution |
|---|---|
| Which movement types → service book | Spec §4.5: "appointment, release, transfer and charge" → all 7 movement types as above |
| Exact `event_type` label strings | Spec vocabulary + existing free-form `event_type` convention (existing: JOINING, INCREMENT, PRIOR_SERVICE_CREDIT, etc.) → POST_APPOINTMENT, POST_TRANSFER, etc. |
| Post code format | `PostMaster.businessPostCode` if non-null, else `PostMaster.postCode`; stored in `event_description` |
| Location | `PostMaster.regionalOffice` stored in `regional_office_id` FK (already in schema) |
| Pay fields | Null — spec does not mention pay for this event; payroll is POST-09 domain |
| Trigger mechanism | Inline from `PostMovementService.processActivation()` (same transaction), consistent with how `LeaveServiceBookPostingService` is wired |
| POST-09 wiring | Also wired inline here; POST-09 was previously unwired dead code |

---

## 4. Test matrix

| Test class | Type | Coverage |
|---|---|---|
| `Post10ServiceBookEventProcessorTest` | Unit (Mockito) | all 7 movement types map correctly; RELEASE uses source post; JOINING_POSTING uses destination; idempotent replay; non-EFFECTIVE event rejected; null relevant post writes entry without post FKs |
| `Post10ServiceBookEventProcessorIT` | Testcontainers IT | JOINING_POSTING end-to-end (SB entry fields verified); idempotency (second `process()` returns same consumption, no duplicate SB row); RELEASE uses source post details |
| `PostMovementServiceTest` | Unit | updated constructor mocks for post09/post10 processors; activate() calls both processors |

---

## 5. Migration status

**V149 not created.** All data fits existing `employee_service_book` columns.

`application-schema-validation.yml flyway.target` remains `"148"` (no change).

---

## 6. Release prerequisites

- V148 must be live on the target database (it is on jcihrms-local-db as of 2026-09-30).
- No V149 migration to apply — no pre-release approval needed for schema.
- Operational: `Post10ServiceBookEventProcessor` is wired inline; it runs synchronously on the
  first EFFECTIVE movement after deployment. Existing service-book entries are unaffected.
- The POST-09 processor is also wired inline by this change; existing EFFECTIVE events (those
  before this deployment) will not be back-filled. Back-fill is out of scope for POST-10.

---

## 7. Go/no-go

**Go.** Scope fully determinable from existing spec and code. No new migration. No blocking
business decision. Test coverage: unit + Testcontainers IT. Backward-compatible addition.
