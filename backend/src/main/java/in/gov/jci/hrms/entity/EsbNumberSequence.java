package in.gov.jci.hrms.entity;
import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.persistence.*;
import java.time.Instant;
@Entity @Table(name="esb_number_sequence")
public class EsbNumberSequence {
 @Id private Long id;
 @Column(name="last_allocated_number", nullable=false) private Long lastAllocatedNumber;
 @JsonFormat(pattern="dd-MM-yyyy HH:mm:ss", timezone="Asia/Kolkata") @Column(name="updated_at", nullable=false) private Instant updatedAt;
 protected EsbNumberSequence(){} public Long getId(){return id;} public Long getLastAllocatedNumber(){return lastAllocatedNumber;} public Instant getUpdatedAt(){return updatedAt;}
}
