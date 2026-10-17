package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;import java.time.format.DateTimeFormatter;import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** V137 append-only, month-partitioned SHA-256 security event chain. Each record has its own transaction so security rejections survive document rollback. */
@Service
public class PersistentSecurityEventService implements SecurityEventService {
 private static final String ZERO="0".repeat(64); private final JdbcTemplate jdbc; private final ObjectMapper json; private final Clock clock;
 @Autowired
 public PersistentSecurityEventService(JdbcTemplate jdbc,ObjectMapper json){this(jdbc,json,Clock.systemUTC());}
 PersistentSecurityEventService(JdbcTemplate jdbc,ObjectMapper json,Clock clock){this.jdbc=jdbc;this.json=json;this.clock=clock;}
 @Override @Transactional(propagation=Propagation.REQUIRES_NEW)
 public void record(String category,String severity,Long actorId,Long subjectId,UUID correlationId,String reasonCode,Map<String,Object> context){
  Instant now=Instant.now(clock); String stream="EPF_SECURITY_"+DateTimeFormatter.ofPattern("yyyy_MM").withZone(ZoneOffset.UTC).format(now); Map<String,Object> safe=context==null?Map.of():Map.copyOf(context);
  jdbc.update("insert into security_event_stream_heads(stream_key,next_sequence,last_hash) values (?,1,?) on conflict (stream_key) do nothing",stream,ZERO);
  Map<String,Object> head=jdbc.queryForMap("select next_sequence,last_hash from security_event_stream_heads where stream_key=? for update",stream);
  long seq=((Number)head.get("next_sequence")).longValue(); String previous=(String)head.get("last_hash"); String hash=SecurityEventHasher.hash(previous,seq,category,severity,reasonCode,safe);
  try { String body=json.writeValueAsString(new TreeMap<>(safe)); jdbc.update("insert into security_events(stream_key,sequence,previous_hash,event_hash,category,severity,actor_employee_id,subject_employee_id,correlation_id,reason_code,safe_context,occurred_at) values (?,?,?,?,?,?,?,?,?,?,cast(? as jsonb),?)",stream,seq,previous,hash,category,severity,actorId,subjectId,correlationId,reasonCode,body,java.sql.Timestamp.from(now)); }
  catch(Exception e){throw new IllegalStateException("SECURITY_EVENT_PERSIST_FAILED",e);}
  jdbc.update("update security_event_stream_heads set next_sequence=?,last_hash=? where stream_key=?",seq+1,hash,stream);
 }
}
