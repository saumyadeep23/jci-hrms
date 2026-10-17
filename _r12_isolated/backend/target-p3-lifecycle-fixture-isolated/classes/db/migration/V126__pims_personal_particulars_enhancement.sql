-- PIMS Personal Particulars Enhancement: Religion + derived National Minority
-- Classification, Height (Feet/Inches), Service Book Number, Mother Language
-- (Eighth Schedule to the Constitution of India), Personal Mark of
-- Identification. Purely additive - no existing table/column is altered or
-- dropped, and no legacy employee data is fabricated (every new employees
-- column below is nullable). The Personal File / document-repository
-- enhancement (EmployeeDocument) is a separate, later change and is not
-- touched here.

-- 1. Religion master ---------------------------------------------------------
-- National Religious Minority classification is a fixed attribute of the
-- religion itself (minority_classification), never an independently editable
-- employee field - see Employee.deriveNationalMinorityClassification().
CREATE TABLE religion_master (
    id                       BIGSERIAL PRIMARY KEY,
    code                     VARCHAR(30)  NOT NULL,
    label                    VARCHAR(50)  NOT NULL,
    minority_classification  VARCHAR(20)  NOT NULL,
    is_active                BOOLEAN      NOT NULL DEFAULT true,
    created_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT uq_religion_master_code UNIQUE (code),
    CONSTRAINT ck_religion_master_minority_classification
        CHECK (minority_classification IN ('MINORITY', 'NON_MINORITY', 'NOT_DETERMINABLE'))
);

INSERT INTO religion_master (code, label, minority_classification) VALUES
    ('HINDU',             'Hindu',                  'NON_MINORITY'),
    ('MUSLIM',            'Muslim',                 'MINORITY'),
    ('CHRISTIAN',         'Christian',              'MINORITY'),
    ('SIKH',              'Sikh',                   'MINORITY'),
    ('BUDDHIST',          'Buddhist',               'MINORITY'),
    ('PARSI_ZOROASTRIAN', 'Parsi / Zoroastrian',    'MINORITY'),
    ('JAIN',              'Jain',                   'MINORITY'),
    ('OTHER',             'Other',                  'NOT_DETERMINABLE'),
    ('UNDISCLOSED',       'Prefer not to disclose', 'NOT_DETERMINABLE');

-- 2. Mother Language master (the 22 languages of the Eighth Schedule) -------
-- Deliberately data, not a Java enum, so the approved population can be
-- governed without a code change. Distinct from the pre-existing free-text
-- employees.mother_tongue (V27) - see Employee.java/EmployeeService javadoc
-- for why the two are not merged.
CREATE TABLE language_master (
    id          BIGSERIAL PRIMARY KEY,
    code        VARCHAR(20)  NOT NULL,
    label       VARCHAR(50)  NOT NULL,
    is_active   BOOLEAN      NOT NULL DEFAULT true,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT uq_language_master_code UNIQUE (code)
);

INSERT INTO language_master (code, label) VALUES
    ('ASSAMESE', 'Assamese'), ('BENGALI', 'Bengali'), ('BODO', 'Bodo'),
    ('DOGRI', 'Dogri'), ('GUJARATI', 'Gujarati'), ('HINDI', 'Hindi'),
    ('KANNADA', 'Kannada'), ('KASHMIRI', 'Kashmiri'), ('KONKANI', 'Konkani'),
    ('MAITHILI', 'Maithili'), ('MALAYALAM', 'Malayalam'), ('MANIPURI', 'Manipuri'),
    ('MARATHI', 'Marathi'), ('NEPALI', 'Nepali'), ('ODIA', 'Odia'),
    ('PUNJABI', 'Punjabi'), ('SANSKRIT', 'Sanskrit'), ('SANTHALI', 'Santhali'),
    ('SINDHI', 'Sindhi'), ('TAMIL', 'Tamil'), ('TELUGU', 'Telugu'), ('URDU', 'Urdu');

-- 3. New Employee columns (all nullable - legacy take-on stays NULL/"Not Recorded") --
ALTER TABLE employees
    ADD COLUMN religion_id BIGINT REFERENCES religion_master (id),
    ADD COLUMN height_feet INTEGER,
    ADD COLUMN height_inches INTEGER,
    ADD COLUMN service_book_number INTEGER,
    ADD COLUMN mother_language_id BIGINT REFERENCES language_master (id),
    ADD COLUMN personal_mark_of_identification VARCHAR(255);

ALTER TABLE employees
    ADD CONSTRAINT ck_employees_height_inches_range
        CHECK (height_inches IS NULL OR (height_inches >= 0 AND height_inches <= 11)),
    ADD CONSTRAINT ck_employees_height_feet_non_negative
        CHECK (height_feet IS NULL OR height_feet >= 0),
    ADD CONSTRAINT ck_employees_height_feet_inches_together
        CHECK ((height_feet IS NULL) = (height_inches IS NULL));

-- Same partial-unique-index convention as employee_code/pan_number/cpf_ac_no/
-- hrms_user_id (Employee.java's class javadoc, V2 migration): unique only
-- among non-soft-deleted rows, and only enforced once actually recorded -
-- legacy NULL take-on (Spec Section 12-13) is explicitly allowed.
CREATE UNIQUE INDEX uq_employees_service_book_number
    ON employees (service_book_number)
    WHERE deleted_at IS NULL AND service_book_number IS NOT NULL;

CREATE INDEX idx_employees_religion_id ON employees (religion_id);
CREATE INDEX idx_employees_mother_language_id ON employees (mother_language_id);
