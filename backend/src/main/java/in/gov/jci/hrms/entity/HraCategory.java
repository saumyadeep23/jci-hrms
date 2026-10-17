package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;

/** Read-only canonical HRA city classification master. */
@Entity @Table(name = "hra_categories")
public class HraCategory {
    @Id @Column(name = "category_id") private Integer id;
    @Column(name = "category_code") private String categoryCode;
    @Column(name = "base_hra_percentage") private BigDecimal baseHraPercentage;
    @Column(name = "current_hra_percentage") private BigDecimal currentHraPercentage;
    public Integer getId(){ return id; }
    public String getCategoryCode(){ return categoryCode; }
}
