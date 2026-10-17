package in.gov.jci.hrms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/**
 * Master mapping of a normalized Home Town locality to a metropolitan-area classification,
 * used generically by the Home Town LTC metro-area exclusion rule (LtcRuleType.HOME_TOWN_METRO_EXCLUSION).
 *
 * <p>No production rows are seeded by any migration: the authoritative list of localities
 * constituting an excluded metropolitan area (per the applicable DoPT/JCI rule) is policy data
 * that must be entered by an authorised policy admin, never invented by application code.
 */
@Entity
@Table(name = "ltc_metro_area_localities")
public class LtcMetroAreaLocality {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "locality_normalized", nullable = false, length = 150)
    private String localityNormalized;

    @Column(name = "district", length = 100)
    private String district;

    @Column(name = "state", nullable = false, length = 100)
    private String state;

    @Column(name = "metro_area_code", nullable = false, length = 40)
    private String metroAreaCode;

    @Column(name = "metro_area_name", nullable = false, length = 150)
    private String metroAreaName;

    @Column(name = "source_reference", length = 300)
    private String sourceReference;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public LtcMetroAreaLocality() {}

    public Long getId() { return id; }

    public String getLocalityNormalized() { return localityNormalized; }
    public void setLocalityNormalized(String localityNormalized) { this.localityNormalized = localityNormalized; }

    public String getDistrict() { return district; }
    public void setDistrict(String district) { this.district = district; }

    public String getState() { return state; }
    public void setState(String state) { this.state = state; }

    public String getMetroAreaCode() { return metroAreaCode; }
    public void setMetroAreaCode(String metroAreaCode) { this.metroAreaCode = metroAreaCode; }

    public String getMetroAreaName() { return metroAreaName; }
    public void setMetroAreaName(String metroAreaName) { this.metroAreaName = metroAreaName; }

    public String getSourceReference() { return sourceReference; }
    public void setSourceReference(String sourceReference) { this.sourceReference = sourceReference; }

    public Instant getCreatedAt() { return createdAt; }

    /** Normalizes a free-text Home Town/location string for lookup: uppercase, trimmed, single-spaced. */
    public static String normalize(String raw) {
        if (raw == null) return null;
        return raw.strip().toUpperCase().replaceAll("\\s+", " ");
    }
}
