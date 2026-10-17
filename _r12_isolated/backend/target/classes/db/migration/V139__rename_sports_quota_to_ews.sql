-- Safe for databases where the EWS column was already renamed manually.
DO $$
DECLARE
    has_sports_quota BOOLEAN;
    has_ews          BOOLEAN;
BEGIN
    SELECT EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'public'
          AND table_name = 'employee_social_profiles'
          AND column_name = 'is_sports_quota'
    ) INTO has_sports_quota;

    SELECT EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'public'
          AND table_name = 'employee_social_profiles'
          AND column_name = 'is_ews'
    ) INTO has_ews;

    IF has_sports_quota AND NOT has_ews THEN
        ALTER TABLE public.employee_social_profiles
            RENAME COLUMN is_sports_quota TO is_ews;
    ELSIF has_sports_quota AND has_ews THEN
        RAISE EXCEPTION
            'Both is_sports_quota and is_ews exist; manual reconciliation is required.';
    ELSIF NOT has_sports_quota AND NOT has_ews THEN
        RAISE EXCEPTION
            'Neither is_sports_quota nor is_ews exists on employee_social_profiles.';
    END IF;
END $$;

ALTER TABLE public.personal_particulars_change_requests
    DROP CONSTRAINT IF EXISTS ck_ppcr_particular_type;

UPDATE public.personal_particulars_change_requests
SET particular_type = 'EWS'
WHERE particular_type = 'SPORTS_QUOTA';

ALTER TABLE public.personal_particulars_change_requests
    ADD CONSTRAINT ck_ppcr_particular_type
        CHECK (
            particular_type IN (
                'EWS',
                'EX_SERVICEMEN',
                'DISABILITY_PARTICULARS',
                'RELIGION',
                'MOTHER_LANGUAGE'
            )
        );
