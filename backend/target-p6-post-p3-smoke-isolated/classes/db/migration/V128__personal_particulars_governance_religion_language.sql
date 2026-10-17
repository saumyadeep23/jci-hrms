-- PIMS Integrated Phase 2 continuation - extends the existing V127 change-request
-- engine (personal_particulars_change_requests) to cover two more Personal &
-- Bio-Data fields: Religion and Mother Language. Both already had a fully-built
-- backend (religion_master/language_master, Employee.religion/motherLanguage FKs,
-- V126) but NO frontend surface anywhere - the defect observed this phase is
-- purely a missing UI, not a missing schema/write-path. This migration does not
-- touch V127's schema beyond widening its own particular_type vocabulary - no
-- table is dropped, renamed, or rewritten (per this phase's own instruction not
-- to rewrite V127).
--
-- National Minority Classification is NOT added as a particular_type - it
-- remains purely derived (Employee.deriveNationalMinorityClassification(),
-- V126) and is never independently requested/approved; a RELIGION request's
-- snapshot carries the classification for display only (see
-- PersonalParticularsSnapshot.nationalMinorityClassification), recomputed
-- fresh at every read, never itself a target of approval.

ALTER TABLE personal_particulars_change_requests
    DROP CONSTRAINT ck_ppcr_particular_type;

ALTER TABLE personal_particulars_change_requests
    ADD CONSTRAINT ck_ppcr_particular_type
        CHECK (particular_type IN ('SPORTS_QUOTA', 'EX_SERVICEMEN', 'DISABILITY_PARTICULARS', 'RELIGION', 'MOTHER_LANGUAGE'));

-- Evidence remains optional for both new types by default (no JCI policy found
-- requiring a caste/religion certificate or a language-proficiency document for
-- a Personal & Bio-Data correction) - ck_ppcr_disability_requires_evidence is
-- untouched (it only ever constrained DISABILITY_PARTICULARS) and no equivalent
-- mandatory-evidence constraint is added for RELIGION/MOTHER_LANGUAGE. See the
-- Phase 2 continuation report's RELIGION_EVIDENCE_POLICY /
-- MOTHER_LANGUAGE_EVIDENCE_POLICY business-confirmation entries.
