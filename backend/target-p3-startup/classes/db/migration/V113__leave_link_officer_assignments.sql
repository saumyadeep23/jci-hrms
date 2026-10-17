-- Link Officer: a temporary WORK-CONTINUITY officer designated for an employee proceeding on leave of more than 3 days.
-- Completely separate from the sanction/forwarding route (LeaveSanctionAuthorityResolver, frozen route, PIMS hierarchy, post incumbency,
-- functional-authority assignments): a Link Officer is never a route node, never a substitute sanctioning authority and acquires no post,
-- reporting authority, HRMS permission or sanctioning power. Forward-only, generic, no data changes.

CREATE TABLE leave_link_officer_assignments (
    id BIGSERIAL PRIMARY KEY,
    leave_application_id BIGINT NOT NULL REFERENCES leave_applications(id),
    link_officer_employee_id BIGINT NOT NULL REFERENCES employees(id),
    selected_by_employee_id BIGINT NOT NULL REFERENCES employees(id),
    effective_from DATE NOT NULL,
    effective_to DATE NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    selection_remarks VARCHAR(500),
    warnings_accepted BOOLEAN NOT NULL DEFAULT FALSE,
    conflict_summary VARCHAR(1000),
    intimation_status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    intimated_at TIMESTAMPTZ,
    acknowledged_at TIMESTAMPTZ,
    acknowledgement_remarks VARCHAR(500),
    supersedes_id BIGINT REFERENCES leave_link_officer_assignments(id),
    superseded_by_id BIGINT REFERENCES leave_link_officer_assignments(id),
    ended_at TIMESTAMPTZ,
    ended_by_employee_id BIGINT REFERENCES employees(id),
    end_reason VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_link_officer_status CHECK (status IN ('ACTIVE','REVALIDATION_REQUIRED','SUPERSEDED','CANCELLED')),
    CONSTRAINT ck_link_officer_period CHECK (effective_from <= effective_to),
    CONSTRAINT ck_link_officer_intimation CHECK (intimation_status IN ('PENDING','SENT','FAILED','NO_ADDRESS')),
    CONSTRAINT ck_link_officer_selector CHECK (selected_by_employee_id <> link_officer_employee_id)
);
-- at most one live assignment per leave application
CREATE UNIQUE INDEX uq_link_officer_live_per_leave ON leave_link_officer_assignments(leave_application_id) WHERE status IN ('ACTIVE','REVALIDATION_REQUIRED');
CREATE INDEX ix_link_officer_person_period ON leave_link_officer_assignments(link_officer_employee_id, effective_from, effective_to) WHERE status IN ('ACTIVE','REVALIDATION_REQUIRED');
CREATE INDEX ix_link_officer_leave ON leave_link_officer_assignments(leave_application_id, id);

CREATE TABLE leave_link_officer_events (
    id BIGSERIAL PRIMARY KEY,
    assignment_id BIGINT NOT NULL REFERENCES leave_link_officer_assignments(id),
    event_type VARCHAR(30) NOT NULL,
    actor_employee_id BIGINT REFERENCES employees(id),
    detail VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_link_officer_event_type CHECK (event_type IN
        ('ASSIGNED','INTIMATED','INTIMATION_FAILED','ACKNOWLEDGED','SUPERSEDED','CANCELLED','REVALIDATION_REQUIRED'))
);
CREATE INDEX ix_link_officer_events_assignment ON leave_link_officer_events(assignment_id, id);

-- History is never rewritten: assignment content is immutable; only lifecycle columns move, and an ended row can never be reopened.
CREATE OR REPLACE FUNCTION protect_link_officer_assignment() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Link Officer assignments are immutable history and cannot be deleted';
    END IF;
    IF (NEW.leave_application_id, NEW.link_officer_employee_id, NEW.selected_by_employee_id, NEW.effective_from, NEW.effective_to,
        NEW.selection_remarks, NEW.warnings_accepted, NEW.conflict_summary, NEW.supersedes_id, NEW.created_at)
       IS DISTINCT FROM
       (OLD.leave_application_id, OLD.link_officer_employee_id, OLD.selected_by_employee_id, OLD.effective_from, OLD.effective_to,
        OLD.selection_remarks, OLD.warnings_accepted, OLD.conflict_summary, OLD.supersedes_id, OLD.created_at) THEN
        RAISE EXCEPTION 'Link Officer assignment content is immutable; supersede it with a new assignment';
    END IF;
    IF OLD.status IN ('SUPERSEDED','CANCELLED') AND NEW.status <> OLD.status THEN
        RAISE EXCEPTION 'An ended Link Officer assignment cannot be reopened';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_link_officer_assignment_immutable BEFORE UPDATE OR DELETE ON leave_link_officer_assignments
    FOR EACH ROW EXECUTE FUNCTION protect_link_officer_assignment();
CREATE OR REPLACE FUNCTION reject_link_officer_event_mutation() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'Link Officer audit events are append-only';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_link_officer_event_no_change BEFORE UPDATE OR DELETE ON leave_link_officer_events
    FOR EACH ROW EXECUTE FUNCTION reject_link_officer_event_mutation();
