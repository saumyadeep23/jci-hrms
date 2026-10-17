package in.gov.jci.hrms.entity;

/** Source of the Home Town value resolved during LTC eligibility evaluation. */
public enum LtcHomeTownSource {
    /** Dedicated LTC Home Town in PIMS Core (employees.ltc_home_town). Takes precedence. */
    LTC_HOME_TOWN,
    /** Permanent Address (PIMS Core) used as fallback when no dedicated LTC Home Town is set. */
    PERMANENT_ADDRESS_FALLBACK
}
