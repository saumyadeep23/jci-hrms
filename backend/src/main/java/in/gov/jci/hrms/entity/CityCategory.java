package in.gov.jci.hrms.entity;

import jakarta.persistence.*;

/** Canonical city master; TA/DA derives X_CITY only from HRA category X. */
@Entity @Table(name = "city_categories")
public class CityCategory {
    @Id @Column(name = "city_id") private Integer id;
    @Column(name = "city_name") private String cityName;
    @Column(name = "state_code") private String stateCode;
    @Column(name = "is_urban_agglomeration") private boolean urbanAgglomeration;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "category_id", nullable = false) private HraCategory hraCategory;
    public Integer getId(){ return id; }
    public String getCityName(){ return cityName; }
    public String getStateCode(){ return stateCode; }
    public HraCategory getHraCategory(){ return hraCategory; }
    public String tadaCityClass(){ return hraCategory != null && "X".equals(hraCategory.getCategoryCode()) ? "X_CITY" : "OTHERS"; }
}
