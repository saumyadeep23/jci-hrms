-- Schema SAFETY support for keeping automated-test fixtures out of operational data (see docs/audit/PIMS_MASTER_DATA_FORENSIC_AUDIT.md).
-- Structure only: NO data is classified or changed here - every existing row is GENUINE. Fixtures are identified and quarantined by the separate,
-- controlled maintenance script docs/data-maintenance/pims_fixture_quarantine.sql, never by a rule embedded in Flyway (a production deployment must not
-- be able to reclassify legitimate records because they resemble a test pattern). Forward-only; V103-V115 untouched.

ALTER TABLE employees    ADD COLUMN data_classification VARCHAR(20) NOT NULL DEFAULT 'GENUINE';
ALTER TABLE departments  ADD COLUMN data_classification VARCHAR(20) NOT NULL DEFAULT 'GENUINE';
ALTER TABLE designations ADD COLUMN data_classification VARCHAR(20) NOT NULL DEFAULT 'GENUINE';

ALTER TABLE employees    ADD CONSTRAINT ck_employees_data_classification    CHECK (data_classification IN ('GENUINE','TEST_FIXTURE'));
ALTER TABLE departments  ADD CONSTRAINT ck_departments_data_classification  CHECK (data_classification IN ('GENUINE','TEST_FIXTURE'));
ALTER TABLE designations ADD CONSTRAINT ck_designations_data_classification CHECK (data_classification IN ('GENUINE','TEST_FIXTURE'));

-- A quarantined fixture can never be an operational (working) employee, and a fixture master is always deactivated (existing deleted_at semantics).
ALTER TABLE employees    ADD CONSTRAINT ck_employees_fixture_not_operational
    CHECK (data_classification = 'GENUINE' OR status NOT IN ('ACTIVE','ON_PROBATION','ON_LEAVE'));
ALTER TABLE departments  ADD CONSTRAINT ck_departments_fixture_deactivated  CHECK (data_classification = 'GENUINE' OR deleted_at IS NOT NULL);
ALTER TABLE designations ADD CONSTRAINT ck_designations_fixture_deactivated CHECK (data_classification = 'GENUINE' OR deleted_at IS NOT NULL);

CREATE INDEX ix_employees_fixture ON employees(id) WHERE data_classification <> 'GENUINE';
