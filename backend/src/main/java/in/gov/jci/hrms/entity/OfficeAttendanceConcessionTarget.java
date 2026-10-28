package in.gov.jci.hrms.entity;
import jakarta.persistence.*;
@Entity @Table(name="office_attendance_concession_targets")
public class OfficeAttendanceConcessionTarget {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch=FetchType.LAZY, optional=false) @JoinColumn(name="concession_id") private OfficeAttendanceConcession concession;
 @Enumerated(EnumType.STRING) @Column(name="target_type",nullable=false) private OfficeAttendanceConcessionTargetType targetType;
 @Column(name="target_id") private Long targetId;
 protected OfficeAttendanceConcessionTarget(){}
 public OfficeAttendanceConcessionTarget(OfficeAttendanceConcession c,OfficeAttendanceConcessionTargetType t,Long id){concession=c;targetType=t;targetId=id;}
 public OfficeAttendanceConcession getConcession(){return concession;} public OfficeAttendanceConcessionTargetType getTargetType(){return targetType;} public Long getTargetId(){return targetId;}
}
