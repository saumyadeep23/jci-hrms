package in.gov.jci.hrms.service;
import java.time.Instant; import java.util.*;
/** Release 13 authority boundary for R&P case freezing and seniority ordering. */
public interface RpSeniorityAdapter { boolean isAuthoritative(UUID versionId); List<SeniorityCandidateDTO> getActiveCandidates(UUID versionId, Instant cutOffDate); }
