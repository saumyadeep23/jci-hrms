package in.gov.jci.hrms.entity;

/**
 * The restricted Personal Details attributes governed by
 * {@link PersonalParticularsChangeRequest} (PIMS Personal Particulars Phase
 * 2 + Integrated Phase 2 continuation, V127/V128). DISABILITY_PARTICULARS is
 * deliberately a single composite type covering status+type+percentage
 * together (Spec Section 92) rather than three separate types - a request
 * can never approve a partial/contradictory disability state.
 *
 * <p>RELIGION/MOTHER_LANGUAGE were added in V128 - single-field types, same
 * shape as EWS/EX_SERVICEMEN. National Minority Classification is
 * deliberately NOT its own type here - it is always derived from Religion
 * (never independently requested/approved - see PersonalParticularsSnapshot).
 */
public enum PersonalParticularType {
    EWS,
    EX_SERVICEMEN,
    DISABILITY_PARTICULARS,
    RELIGION,
    MOTHER_LANGUAGE
}
