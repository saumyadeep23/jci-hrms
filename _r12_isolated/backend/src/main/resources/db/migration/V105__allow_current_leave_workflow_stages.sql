-- V65 introduced this constraint before the explicit draft/verification/hold
-- lifecycle existed. Keep the database contract aligned with LeaveWorkflowStage
-- so a newly saved DRAFT is persistable and submission can advance atomically.
ALTER TABLE leave_applications
    DROP CONSTRAINT ck_leave_applications_workflow_stage;

ALTER TABLE leave_applications
    ADD CONSTRAINT ck_leave_applications_workflow_stage
        CHECK (workflow_stage IN (
            'DRAFT',
            'PENDING_VERIFICATION',
            'BALANCE_HELD',
            'SUBMITTED',
            'RECOMMENDED',
            'SANCTIONED',
            'REJECTED',
            'CANCELLED'
        ));
